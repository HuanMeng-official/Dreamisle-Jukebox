package me.huanmeng.client;

import java.util.List;

public record PlayerSnapshot(
	boolean connected,
	boolean playing,
	long currentTimeMs,
	long durationMs,
	long receivedAtMs,
	double volume,
	String playMode,
	String trackUri,
	String trackTitle,
	String trackArtist,
	String trackAlbum,
	String lyricText,
	String lyricSecondText,
	String lyricPrevText,
	String lyricTranslation,
	String lyricNextText,
	String lyricNext2Text,
	List<LyricWord> lyricWords,
	long trackChangedAtMs
) {
	public record LyricWord(long timeMs, long endTimeMs, String text) {}

	public static final PlayerSnapshot DISCONNECTED = new PlayerSnapshot(
		false,
		false,
		0L,
		0L,
		0L,
		1.0,
		"loop",
		"",
		"",
		"",
		"",
		"",
		"",
		"",
		"",
		"",
		"",
		List.of(),
		0L
	);

	public long estimatedPositionMs() {
		if (!connected) return 0L;
		long pos = currentTimeMs;
		if (playing && receivedAtMs > 0L) {
			long elapsed = Math.max(0L, System.currentTimeMillis() - receivedAtMs);
			pos += elapsed;
		}
		if (durationMs > 0L) {
			pos = Math.min(pos, durationMs);
		}
		return Math.max(0L, pos);
	}

	public boolean hasTrack() {
		return connected && trackTitle != null && !trackTitle.isBlank();
	}
}
