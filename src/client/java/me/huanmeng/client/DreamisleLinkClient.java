package me.huanmeng.client;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import me.huanmeng.DreamisleJukebox;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 本地 WebSocket 客户端（JDK 25 java.net.http），支持断线退避自动重连。
 */
public final class DreamisleLinkClient {
	private static final Gson GSON = new Gson();
	private static final long[] RECONNECT_DELAYS_MS = {1500L, 3000L, 5000L, 8000L};

	private final JukeboxConfig config;
	private final CoverTextureCache coverCache;
	private final HttpClient httpClient;
	private final ScheduledExecutorService executor;
	private final AtomicReference<PlayerSnapshot> snapshotRef = new AtomicReference<>(PlayerSnapshot.DISCONNECTED);
	private final AtomicReference<WebSocket> socketRef = new AtomicReference<>(null);
	private final AtomicBoolean stopped = new AtomicBoolean(false);
	private final AtomicBoolean connecting = new AtomicBoolean(false);
	private final ConcurrentLinkedQueue<String> sendQueue = new ConcurrentLinkedQueue<>();
	private final AtomicBoolean sendInProgress = new AtomicBoolean(false);

	private int reconnectAttempt = 0;
	private ScheduledFuture<?> reconnectFuture = null;

	public DreamisleLinkClient(JukeboxConfig config, CoverTextureCache coverCache) {
		this.config = config;
		this.coverCache = coverCache;
		this.executor = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "dreamisle-link-ws");
			t.setDaemon(true);
			return t;
		});
		this.httpClient = HttpClient.newBuilder()
			.connectTimeout(Duration.ofSeconds(3))
			.executor(executor)
			.build();
	}

	public PlayerSnapshot getSnapshot() {
		return snapshotRef.get();
	}

	public void start() {
		stopped.set(false);
		reconnectAttempt = 0;
		executor.execute(this::connectNow);
	}

	public void reconnect() {
		executor.execute(() -> {
			cancelScheduledReconnect();
			closeActiveSocket();
			snapshotRef.set(PlayerSnapshot.DISCONNECTED);
			coverCache.clear();
			reconnectAttempt = 0;
			connectNow();
		});
	}

	public void shutdown() {
		shutdown(false);
	}

	public void shutdown(boolean pauseBeforeClose) {
		stopped.set(true);
		cancelScheduledReconnect();
		if (pauseBeforeClose) {
			sendPauseSyncOnExit();
		}
		closeActiveSocket();
		snapshotRef.set(PlayerSnapshot.DISCONNECTED);
		coverCache.clear();
		executor.shutdownNow();
	}

	private void sendPauseSyncOnExit() {
		WebSocket ws = socketRef.get();
		if (ws == null) return;
		try {
			// 等待当前在途发送帧完成（最多 150ms），避免并发 sendText 冲突
			long waitDeadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(150);
			while (sendInProgress.get() && System.nanoTime() < waitDeadline) {
				Thread.sleep(5);
			}
			sendQueue.clear();
			String payload = "{\"type\":\"cmd\",\"action\":\"pause\"}";
			ws.sendText(payload, true).get(350, TimeUnit.MILLISECONDS);
		} catch (Exception e) {
			DreamisleJukebox.LOGGER.debug("Failed to send pause on exit: {}", e.getMessage());
		}
	}

	public void sendToggle() {
		sendCommand("toggle", null);
	}

	public void sendPlay() {
		sendCommand("play", null);
	}

	public void sendPause() {
		sendCommand("pause", null);
	}

	public void sendNext() {
		sendCommand("next", null);
	}

	public void sendPrev() {
		sendCommand("prev", null);
	}

	public void sendSeek(double seconds) {
		if (!Double.isFinite(seconds) || seconds < 0) return;
		PlayerSnapshot prev = snapshotRef.get();
		if (prev.connected()) {
			long clampedMs = Math.round(seconds * 1000.0);
			if (prev.durationMs() > 0L) {
				clampedMs = Math.min(prev.durationMs(), Math.max(0L, clampedMs));
			}
			snapshotRef.set(new PlayerSnapshot(
				prev.connected(),
				prev.playing(),
				clampedMs,
				prev.durationMs(),
				System.currentTimeMillis(),
				prev.volume(),
				prev.playMode(),
				prev.trackUri(),
				prev.trackTitle(),
				prev.trackArtist(),
				prev.trackAlbum(),
				prev.lyricText(),
				prev.lyricSecondText(),
				prev.lyricPrevText(),
				prev.lyricTranslation(),
				prev.lyricNextText(),
				prev.lyricNext2Text(),
				prev.lyricWords(),
				prev.trackChangedAtMs()
			));
		}
		sendCommand("seek", Map.of("seconds", seconds));
	}

	public void sendSetVolume(double volume) {
		if (!Double.isFinite(volume)) return;
		double clamped = Math.max(0.0, Math.min(1.0, volume));
		PlayerSnapshot prev = snapshotRef.get();
		if (prev.connected()) {
			snapshotRef.set(new PlayerSnapshot(
				prev.connected(),
				prev.playing(),
				prev.currentTimeMs(),
				prev.durationMs(),
				prev.receivedAtMs(),
				clamped,
				prev.playMode(),
				prev.trackUri(),
				prev.trackTitle(),
				prev.trackArtist(),
				prev.trackAlbum(),
				prev.lyricText(),
				prev.lyricSecondText(),
				prev.lyricPrevText(),
				prev.lyricTranslation(),
				prev.lyricNextText(),
				prev.lyricNext2Text(),
				prev.lyricWords(),
				prev.trackChangedAtMs()
			));
		}
		sendCommand("setVolume", Map.of("volume", clamped));
	}

	public void sendSetPlayMode(String mode) {
		if (mode == null || mode.isBlank()) return;
		sendCommand("setPlayMode", Map.of("mode", mode));
	}

	public void requestSnapshot() {
		sendCommand("getSnapshot", null);
	}

	private void sendCommand(String action, Map<String, Object> extra) {
		if (socketRef.get() == null) return;
		JsonObject obj = new JsonObject();
		obj.addProperty("type", "cmd");
		obj.addProperty("action", action);
		if (extra != null) {
			for (Map.Entry<String, Object> entry : extra.entrySet()) {
				Object v = entry.getValue();
				if (v instanceof Number n) obj.addProperty(entry.getKey(), n);
				else if (v instanceof Boolean b) obj.addProperty(entry.getKey(), b);
				else if (v != null) obj.addProperty(entry.getKey(), v.toString());
			}
		}
		// 串行化入队发送，避免 java.net.http.WebSocket 并发 sendText 触发 IllegalStateException: Send pending
		while (sendQueue.size() >= 64) {
			sendQueue.poll();
		}
		sendQueue.offer(GSON.toJson(obj));
		drainSendQueue();
	}

	private void drainSendQueue() {
		WebSocket ws = socketRef.get();
		if (ws == null) {
			sendQueue.clear();
			sendInProgress.set(false);
			return;
		}
		if (!sendInProgress.compareAndSet(false, true)) return;
		String next = sendQueue.poll();
		if (next == null) {
			sendInProgress.set(false);
			if (!sendQueue.isEmpty()) {
				drainSendQueue();
			}
			return;
		}
		try {
			ws.sendText(next, true).whenComplete((ignored, err) -> {
				sendInProgress.set(false);
				if (err != null) {
					DreamisleJukebox.LOGGER.debug("WebSocket sendText failed: {}", err.getMessage());
				}
				if (!sendQueue.isEmpty() && socketRef.get() != null) {
					drainSendQueue();
				}
			});
		} catch (Exception e) {
			sendInProgress.set(false);
			DreamisleJukebox.LOGGER.debug("WebSocket sendText threw: {}", e.getMessage());
		}
	}

	private void connectNow() {
		if (stopped.get()) return;
		if (!connecting.compareAndSet(false, true)) return;

		String host = (config.host == null || config.host.isBlank()) ? "127.0.0.1" : config.host.trim();
		int port = (config.port >= 1024 && config.port <= 65535) ? config.port : 23761;
		String url = "ws://" + host + ":" + port + "/ws";
		if (config.token != null && !config.token.isBlank()) {
			url += "?token=" + URLEncoder.encode(config.token.trim(), StandardCharsets.UTF_8);
		}

		WebSocket.Builder builder = httpClient.newWebSocketBuilder()
			.connectTimeout(Duration.ofSeconds(3));
		if (config.token != null && !config.token.isBlank()) {
			builder.header("X-Dreamisle-Token", config.token.trim());
		}

		builder.buildAsync(URI.create(url), new ListenerImpl())
			.whenComplete((ws, err) -> {
				connecting.set(false);
				if (err != null || ws == null) {
					if (reconnectAttempt == 0) {
						DreamisleJukebox.LOGGER.info("Dreamisle Link not reachable at {}:{}, will auto-retry", host, port);
					}
					scheduleReconnect();
					return;
				}
				if (stopped.get()) {
					ws.sendClose(WebSocket.NORMAL_CLOSURE, "stopping");
					return;
				}
				socketRef.set(ws);
				reconnectAttempt = 0;
				DreamisleJukebox.LOGGER.info("Connected to Dreamisle Link at {}:{}", host, port);
			});
	}

	private void closeActiveSocket() {
		sendQueue.clear();
		sendInProgress.set(false);
		WebSocket ws = socketRef.getAndSet(null);
		if (ws != null) {
			try {
				ws.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
			} catch (Exception ignored) {
			}
		}
	}

	private void cancelScheduledReconnect() {
		if (reconnectFuture != null) {
			reconnectFuture.cancel(false);
			reconnectFuture = null;
		}
	}

	private void scheduleReconnect() {
		if (stopped.get()) return;
		executor.execute(() -> {
			if (stopped.get() || socketRef.get() != null) return;
			cancelScheduledReconnect();
			int idx = Math.min(reconnectAttempt, RECONNECT_DELAYS_MS.length - 1);
			long delay = RECONNECT_DELAYS_MS[idx];
			reconnectAttempt++;
			reconnectFuture = executor.schedule(this::connectNow, delay, TimeUnit.MILLISECONDS);
		});
	}

	private void handleMessage(String raw) {
		JsonObject root;
		try {
			JsonElement parsed = JsonParser.parseString(raw);
			if (!parsed.isJsonObject()) return;
			root = parsed.getAsJsonObject();
		} catch (Exception e) {
			return;
		}

		String type = getString(root, "type", "");
		long now = System.currentTimeMillis();
		PlayerSnapshot prev = snapshotRef.get();

		switch (type) {
			case "snapshot" -> {
				TrackFields track = parseTrack(root.get("track"), prev);
				boolean trackChanged = !Objects.equals(track.uri, prev.trackUri()) && !track.title.isBlank();
				long changedAt = trackChanged ? now : prev.trackChangedAtMs();

				String lyricText = "";
				String lyricSecond = "";
				String lyricPrev = "";
				String lyricTranslation = "";
				String lyricNext = "";
				String lyricNext2 = "";
				List<PlayerSnapshot.LyricWord> words = List.of();
				if (root.has("lyric") && root.get("lyric").isJsonObject()) {
					JsonObject lyr = root.getAsJsonObject("lyric");
					lyricText = getString(lyr, "text", "");
					lyricSecond = getString(lyr, "secondText", "");
					lyricPrev = getString(lyr, "prevText", "");
					lyricTranslation = getString(lyr, "translation", "");
					lyricNext = getString(lyr, "nextText", "");
					lyricNext2 = getString(lyr, "next2Text", "");
					words = parseWords(lyr.get("words"));
				}

				PlayerSnapshot next = new PlayerSnapshot(
					true,
					getBool(root, "playing", false),
					getLong(root, "currentTimeMs", 0L),
					getLong(root, "durationMs", 0L),
					now,
					getDouble(root, "volume", prev.volume()),
					getString(root, "playMode", prev.playMode()),
					track.uri,
					track.title,
					track.artist,
					track.album,
					lyricText,
					lyricSecond,
					lyricPrev,
					lyricTranslation,
					lyricNext,
					lyricNext2,
					words,
					changedAt
				);
				snapshotRef.set(next);

				String coverB64 = getString(root, "coverPngBase64", "");
				if (!coverB64.isBlank()) {
					coverCache.updateFromPngBase64(track.uri, coverB64);
				} else if (trackChanged) {
					coverCache.clear();
				}
			}
			case "state" -> {
				TrackFields track = root.has("track") && !root.get("track").isJsonNull()
					? parseTrack(root.get("track"), prev)
					: new TrackFields(prev.trackUri(), prev.trackTitle(), prev.trackArtist(), prev.trackAlbum());
				boolean trackChanged = !Objects.equals(track.uri, prev.trackUri()) && !track.title.isBlank();
				long changedAt = trackChanged ? now : prev.trackChangedAtMs();

				PlayerSnapshot next = new PlayerSnapshot(
					true,
					getBool(root, "playing", prev.playing()),
					getLong(root, "currentTimeMs", prev.currentTimeMs()),
					getLong(root, "durationMs", prev.durationMs()),
					now,
					getDouble(root, "volume", prev.volume()),
					getString(root, "playMode", prev.playMode()),
					track.uri,
					track.title,
					track.artist,
					track.album,
					trackChanged ? "" : prev.lyricText(),
					trackChanged ? "" : prev.lyricSecondText(),
					trackChanged ? "" : prev.lyricPrevText(),
					trackChanged ? "" : prev.lyricTranslation(),
					trackChanged ? "" : prev.lyricNextText(),
					trackChanged ? "" : prev.lyricNext2Text(),
					trackChanged ? List.of() : prev.lyricWords(),
					changedAt
				);
				snapshotRef.set(next);
			}
			case "lyric" -> {
				String songPath = getString(root, "songPath", "");
				if (!songPath.isBlank() && !prev.trackUri().isBlank() && !songPath.equals(prev.trackUri())) {
					return;
				}
				String text = getString(root, "text", "");
				String secondText = getString(root, "secondText", "");
				String prevText = getString(root, "prevText", "");
				String translation = getString(root, "translation", "");
				String nextText = getString(root, "nextText", "");
				String next2Text = getString(root, "next2Text", "");
				List<PlayerSnapshot.LyricWord> words = parseWords(root.get("words"));
				snapshotRef.set(new PlayerSnapshot(
					true,
					prev.playing(),
					prev.currentTimeMs(),
					prev.durationMs(),
					prev.receivedAtMs(),
					prev.volume(),
					prev.playMode(),
					prev.trackUri(),
					prev.trackTitle(),
					prev.trackArtist(),
					prev.trackAlbum(),
					text,
					secondText,
					prevText,
					translation,
					nextText,
					next2Text,
					words,
					prev.trackChangedAtMs()
				));
			}
			case "cover" -> {
				String songPath = getString(root, "songPath", "");
				String coverB64 = getString(root, "coverPngBase64", "");
				if (!coverB64.isBlank()) {
					coverCache.updateFromPngBase64(songPath, coverB64);
				}
			}
			default -> {
			}
		}
	}

	private record TrackFields(String uri, String title, String artist, String album) {}

	private static TrackFields parseTrack(JsonElement elem, PlayerSnapshot fallback) {
		if (elem == null || !elem.isJsonObject()) {
			return new TrackFields("", "", "", "");
		}
		JsonObject o = elem.getAsJsonObject();
		return new TrackFields(
			getString(o, "uri", ""),
			getString(o, "title", ""),
			getString(o, "artist", ""),
			getString(o, "album", "")
		);
	}

	private static List<PlayerSnapshot.LyricWord> parseWords(JsonElement elem) {
		if (elem == null || !elem.isJsonArray()) return List.of();
		JsonArray arr = elem.getAsJsonArray();
		List<PlayerSnapshot.LyricWord> out = new ArrayList<>(arr.size());
		for (JsonElement item : arr) {
			if (!item.isJsonObject()) continue;
			JsonObject w = item.getAsJsonObject();
			long t = getLong(w, "time", -1L);
			long end = getLong(w, "endTime", t);
			String txt = getString(w, "text", "");
			if (t >= 0L && !txt.isEmpty()) {
				out.add(new PlayerSnapshot.LyricWord(t, Math.max(t, end), txt));
			}
		}
		return out.isEmpty() ? List.of() : List.copyOf(out);
	}

	private static String getString(JsonObject o, String key, String def) {
		JsonElement e = o.get(key);
		return (e != null && e.isJsonPrimitive()) ? e.getAsString() : def;
	}

	private static boolean getBool(JsonObject o, String key, boolean def) {
		JsonElement e = o.get(key);
		return (e != null && e.isJsonPrimitive()) ? e.getAsBoolean() : def;
	}

	private static long getLong(JsonObject o, String key, long def) {
		JsonElement e = o.get(key);
		if (e == null || !e.isJsonPrimitive()) return def;
		try {
			return e.getAsLong();
		} catch (Exception ex) {
			return def;
		}
	}

	private static double getDouble(JsonObject o, String key, double def) {
		JsonElement e = o.get(key);
		if (e == null || !e.isJsonPrimitive()) return def;
		try {
			return e.getAsDouble();
		} catch (Exception ex) {
			return def;
		}
	}

	private final class ListenerImpl implements WebSocket.Listener {
		private final StringBuilder textBuf = new StringBuilder();

		@Override
		public void onOpen(WebSocket webSocket) {
			webSocket.request(1);
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			textBuf.append(data);
			if (last) {
				String full = textBuf.toString();
				textBuf.setLength(0);
				handleMessage(full);
			}
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			if (socketRef.compareAndSet(webSocket, null)) {
				snapshotRef.set(PlayerSnapshot.DISCONNECTED);
				coverCache.clear();
				scheduleReconnect();
			}
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			if (socketRef.compareAndSet(webSocket, null)) {
				snapshotRef.set(PlayerSnapshot.DISCONNECTED);
				coverCache.clear();
				scheduleReconnect();
			}
		}
	}
}
