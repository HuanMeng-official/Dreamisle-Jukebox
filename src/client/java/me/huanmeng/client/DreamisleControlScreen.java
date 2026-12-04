package me.huanmeng.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

/**
 * Dreamisle 风格游戏内轻透播控面板（按热键呼出，不暂停联机游戏）：
 * 展示实时封面、曲目、当前歌词、可拖动进度条与音量条、播放模式及 HUD 快捷开关。
 */
public final class DreamisleControlScreen extends Screen {
	private static final int CARD_W = 316;
	private static final int CARD_H = 216;

	private final JukeboxConfig config;
	private final DreamisleLinkClient client;
	private final CoverTextureCache coverCache;

	private int cardX;
	private int cardY;
	private int progressX;
	private int progressY;
	private int progressW;
	private int volX;
	private int volY;
	private int volW;

	private boolean draggingProgress = false;
	private double localDragProgress = -1.0;
	private long lastLiveSeekSentMs = 0L;
	private boolean draggingVolume = false;
	private double localDragVolume = -1.0;
	private long lastLiveVolSentMs = 0L;

	private Button btnPlayToggle;
	private Button btnMode;
	private Button btnHudToggle;
	private Button btnHudPos;

	public DreamisleControlScreen(
		JukeboxConfig config,
		DreamisleLinkClient client,
		CoverTextureCache coverCache
	) {
		super(Component.translatable("screen.dreamislejukebox.title"));
		this.config = config;
		this.client = client;
		this.coverCache = coverCache;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		super.init();
		cardX = (width - CARD_W) / 2;
		cardY = (height - CARD_H) / 2;

		progressX = cardX + 20;
		progressY = cardY + 124;
		progressW = CARD_W - 40;

		volX = cardX + 210;
		volY = cardY + 156;
		volW = 86;

		// 顶部右侧：HUD 开关 / HUD 位置 / 重连
		btnHudToggle = addRenderableWidget(
			Button.builder(hudToggleLabel(), b -> {
				config.hudEnabled = !config.hudEnabled;
				config.save();
				b.setMessage(hudToggleLabel());
			}).bounds(cardX + CARD_W - 144, cardY + 11, 52, 18).build()
		);

		btnHudPos = addRenderableWidget(
			Button.builder(hudPosLabel(), b -> {
				config.hudPosition = config.hudPosition.next();
				config.save();
				b.setMessage(hudPosLabel());
			}).bounds(cardX + CARD_W - 88, cardY + 11, 40, 18).build()
		);

		addRenderableWidget(
			Button.builder(Component.translatable("screen.dreamislejukebox.reconnect"), b -> client.reconnect())
				.bounds(cardX + CARD_W - 44, cardY + 11, 28, 18)
				.build()
		);

		// 底部播控：模式 / 上一曲 / 播放暂停 / 下一曲
		int ctrlY = cardY + 146;
		btnMode = addRenderableWidget(
			Button.builder(modeLabel(client.getSnapshot().playMode()), b -> {
				String cur = client.getSnapshot().playMode();
				String next = switch (cur) {
					case "loop" -> "one";
					case "one" -> "shuffle";
					default -> "loop";
				};
				client.sendSetPlayMode(next);
			}).bounds(cardX + 20, ctrlY, 44, 22).build()
		);

		addRenderableWidget(
			Button.builder(Component.literal("⏮"), b -> client.sendPrev())
				.bounds(cardX + 70, ctrlY, 32, 22)
				.build()
		);

		btnPlayToggle = addRenderableWidget(
			Button.builder(playLabel(client.getSnapshot().playing()), b -> client.sendToggle())
				.bounds(cardX + 106, ctrlY, 44, 22)
				.build()
		);

		addRenderableWidget(
			Button.builder(Component.literal("⏭"), b -> client.sendNext())
				.bounds(cardX + 154, ctrlY, 32, 22)
				.build()
		);

		// 底部：双行歌词开关
		addRenderableWidget(
			Button.builder(secondLineLabel(), b -> {
				config.showSecondLine = !config.showSecondLine;
				config.save();
				b.setMessage(secondLineLabel());
			}).bounds(cardX + 20, cardY + CARD_H - 30, 82, 18).build()
		);

		addRenderableWidget(
			Button.builder(toastLabel(), b -> {
				config.showTrackToast = !config.showTrackToast;
				config.save();
				b.setMessage(toastLabel());
			}).bounds(cardX + 108, cardY + CARD_H - 30, 82, 18).build()
		);

		client.requestSnapshot();
	}

	@Override
	public void tick() {
		super.tick();
		PlayerSnapshot snap = client.getSnapshot();
		if (btnPlayToggle != null) {
			btnPlayToggle.setMessage(playLabel(snap.playing()));
		}
		if (btnMode != null) {
			btnMode.setMessage(modeLabel(snap.playMode()));
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		// 保持游戏世界可见，仅铺极轻暗紫雾面
		graphics.fill(0, 0, width, height, 0x4C0F0A16);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		PlayerSnapshot snap = client.getSnapshot();

		// 主卡（Dreamisle 暗紫墨色轻透面板 + 细描边）
		graphics.fill(cardX, cardY, cardX + CARD_W, cardY + CARD_H, 0xD4191324);
		graphics.outline(cardX, cardY, CARD_W, CARD_H, 0x36FFFFFF);
		graphics.fill(cardX + 14, cardY + 35, cardX + CARD_W - 14, cardY + 36, 0x1EFFFFFF);

		// 标题与连接态圆点
		int dotColor = snap.connected() ? 0xFF4ADE80 : 0xFFF59E0B;
		graphics.fill(cardX + 18, cardY + 17, cardX + 23, cardY + 22, dotColor);
		graphics.text(font, "Dreamisle", cardX + 29, cardY + 16, 0xFFFDFBFF, false);

		// 中部：封面 + 曲目信息 + 实时歌词
		int coverSize = 62;
		int cx = cardX + 20;
		int cy = cardY + 46;
		if (coverCache.hasCover() && snap.connected()) {
			graphics.blit(CoverTextureCache.COVER_TEXTURE_ID, cx, cy, cx + coverSize, cy + coverSize, 0f, 1f, 0f, 1f);
			graphics.outline(cx, cy, coverSize, coverSize, 0x38FFFFFF);
		} else {
			graphics.fill(cx, cy, cx + coverSize, cy + coverSize, 0xFF282036);
			graphics.outline(cx, cy, coverSize, coverSize, 0x26FFFFFF);
			graphics.centeredText(font, "♪", cx + coverSize / 2, cy + (coverSize - font.lineHeight) / 2, 0xFF9F96B0);
		}

		int metaX = cx + coverSize + 14;
		int metaMaxW = CARD_W - (metaX - cardX) - 18;
		if (!snap.connected()) {
			String offline = Component.translatable("screen.dreamislejukebox.disconnected").getString();
			String hint = "127.0.0.1:" + config.port;
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, offline, metaMaxW), metaX, cy + 12, 0xFFF59E0B, false);
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, hint, metaMaxW), metaX, cy + 28, 0xFFA59DB8, false);
		} else if (!snap.hasTrack()) {
			String idle = Component.translatable("screen.dreamislejukebox.idle").getString();
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, idle, metaMaxW), metaX, cy + 20, 0xFFC5BDD4, false);
		} else {
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, snap.trackTitle(), metaMaxW), metaX, cy + 4, 0xFFFFFFFF, false);
			String sub = snap.trackAlbum().isBlank()
				? snap.trackArtist()
				: snap.trackArtist() + " · " + snap.trackAlbum();
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, sub, metaMaxW), metaX, cy + 18, 0xFFB8AFC9, false);
			String lyric = snap.lyricText().isBlank() ? snap.lyricSecondText() : snap.lyricText();
			if (!lyric.isBlank()) {
				graphics.text(font, DreamisleHudRenderer.trimToWidth(font, lyric, metaMaxW), metaX, cy + 38, 0xFFE5DCF2, false);
			}
		}

		// 进度条（拖动时优先使用本地即时预览，悬停/拖动放大轨道与滑块）
		long durMs = snap.durationMs();
		float ratio;
		long posMs;
		if (draggingProgress && localDragProgress >= 0.0) {
			ratio = (float) Math.max(0.0, Math.min(1.0, localDragProgress));
			posMs = (durMs > 0L) ? Math.round(durMs * ratio) : 0L;
		} else {
			posMs = snap.estimatedPositionMs();
			ratio = (durMs > 0L) ? Math.max(0f, Math.min(1f, (float) posMs / durMs)) : 0f;
		}
		boolean hoverProgress = draggingProgress || isInProgressBar(mouseX, mouseY);
		int trackTop = hoverProgress ? progressY - 1 : progressY;
		int trackBottom = hoverProgress ? progressY + 4 : progressY + 3;
		graphics.fill(progressX, trackTop, progressX + progressW, trackBottom, hoverProgress ? 0x52FFFFFF : 0x33FFFFFF);
		int filledW = Math.round(progressW * ratio);
		if (filledW > 0) {
			graphics.fill(progressX, trackTop, progressX + filledW, trackBottom, 0xFFFFFFFF);
		}
		int knobX = progressX + filledW;
		if (hoverProgress) {
			graphics.fill(knobX - 2, progressY - 4, knobX + 3, progressY + 7, 0xFFFFFFFF);
		} else {
			graphics.fill(knobX - 1, progressY - 3, knobX + 2, progressY + 6, 0xFFFFFFFF);
		}

		String curStr = formatTime(posMs);
		String durStr = formatTime(durMs);
		graphics.text(font, curStr, progressX, progressY + 8, hoverProgress ? 0xFFD9D0EB : 0xFF9F96B0, false);
		graphics.text(font, durStr, progressX + progressW - font.width(durStr), progressY + 8, 0xFF9F96B0, false);

		// 音量条
		double shownVol = (localDragVolume >= 0.0) ? localDragVolume : snap.volume();
		int volPct = (int) Math.round(Math.max(0.0, Math.min(1.0, shownVol)) * 100.0);
		String volText = "Vol " + volPct + "%";
		boolean hoverVol = draggingVolume || isInVolumeBar(mouseX, mouseY);
		graphics.text(font, volText, volX, volY - 12, hoverVol ? 0xFFE5DCF2 : 0xFFAFA7C0, false);
		int volTop = hoverVol ? volY - 1 : volY;
		int volBottom = hoverVol ? volY + 4 : volY + 3;
		graphics.fill(volX, volTop, volX + volW, volBottom, hoverVol ? 0x52FFFFFF : 0x33FFFFFF);
		int volFill = (int) Math.round(volW * Math.max(0.0, Math.min(1.0, shownVol)));
		if (volFill > 0) {
			graphics.fill(volX, volTop, volX + volFill, volBottom, 0xFFFFFFFF);
		}
		if (hoverVol) {
			graphics.fill(volX + volFill - 2, volY - 3, volX + volFill + 3, volY + 6, 0xFFFFFFFF);
		} else {
			graphics.fill(volX + volFill - 1, volY - 2, volX + volFill + 2, volY + 5, 0xFFFFFFFF);
		}

		// 底部分隔线与端口提示
		graphics.fill(cardX + 14, cardY + CARD_H - 36, cardX + CARD_W - 14, cardY + CARD_H - 35, 0x1AFFFFFF);
		String portLabel = ":" + config.port;
		graphics.text(font, portLabel, cardX + CARD_W - 20 - font.width(portLabel), cardY + CARD_H - 25, 0xFF837B96, false);

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			if (isInProgressBar(event.x(), event.y())) {
				setFocused(null);
				setDragging(true);
				draggingProgress = true;
				updateProgressFromX(event.x(), true);
				return true;
			}
			if (isInVolumeBar(event.x(), event.y())) {
				setFocused(null);
				setDragging(true);
				draggingVolume = true;
				updateVolumeFromX(event.x(), true);
				return true;
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (draggingProgress) {
			updateProgressFromX(event.x(), false);
			return true;
		}
		if (draggingVolume) {
			updateVolumeFromX(event.x(), false);
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (draggingProgress) {
			updateProgressFromX(event.x(), true);
			draggingProgress = false;
			localDragProgress = -1.0;
			setDragging(false);
			return true;
		}
		if (draggingVolume) {
			updateVolumeFromX(event.x(), true);
			draggingVolume = false;
			localDragVolume = -1.0;
			setDragging(false);
			return true;
		}
		return super.mouseReleased(event);
	}

	private boolean isInProgressBar(double mx, double my) {
		return mx >= progressX - 6 && mx <= progressX + progressW + 6 && my >= progressY - 10 && my <= progressY + 12;
	}

	private boolean isInVolumeBar(double mx, double my) {
		return mx >= volX - 6 && mx <= volX + volW + 6 && my >= volY - 10 && my <= volY + 12;
	}

	private void updateProgressFromX(double mx, boolean forceSend) {
		PlayerSnapshot snap = client.getSnapshot();
		if (!snap.connected() || snap.durationMs() <= 0L) return;
		double ratio = Math.max(0.0, Math.min(1.0, (mx - progressX) / progressW));
		localDragProgress = ratio;
		long now = System.currentTimeMillis();
		if (forceSend || now - lastLiveSeekSentMs >= 100L) {
			lastLiveSeekSentMs = now;
			client.sendSeek((snap.durationMs() / 1000.0) * ratio);
		}
	}

	private void updateVolumeFromX(double mx, boolean forceSend) {
		double ratio = Math.max(0.0, Math.min(1.0, (mx - volX) / volW));
		localDragVolume = ratio;
		long now = System.currentTimeMillis();
		if (forceSend || now - lastLiveVolSentMs >= 80L) {
			lastLiveVolSentMs = now;
			client.sendSetVolume(ratio);
		}
	}

	private Component hudToggleLabel() {
		return Component.translatable(
			config.hudEnabled ? "screen.dreamislejukebox.hud.on" : "screen.dreamislejukebox.hud.off"
		);
	}

	private Component hudPosLabel() {
		return Component.translatable("screen.dreamislejukebox.pos." + config.hudPosition.name().toLowerCase());
	}

	private Component secondLineLabel() {
		return Component.translatable(
			config.showSecondLine ? "screen.dreamislejukebox.dual.on" : "screen.dreamislejukebox.dual.off"
		);
	}

	private Component toastLabel() {
		return Component.translatable(
			config.showTrackToast ? "screen.dreamislejukebox.toast.on" : "screen.dreamislejukebox.toast.off"
		);
	}

	private static Component playLabel(boolean playing) {
		return Component.literal(playing ? "⏸" : "▶");
	}

	private static Component modeLabel(String mode) {
		return Component.translatable(switch (mode) {
			case "one" -> "screen.dreamislejukebox.mode.one";
			case "shuffle" -> "screen.dreamislejukebox.mode.shuffle";
			default -> "screen.dreamislejukebox.mode.loop";
		});
	}

	private static String formatTime(long ms) {
		long totalSec = Math.max(0L, ms / 1000L);
		long min = totalSec / 60L;
		long sec = totalSec % 60L;
		return String.format("%02d:%02d", min, sec);
	}
}
