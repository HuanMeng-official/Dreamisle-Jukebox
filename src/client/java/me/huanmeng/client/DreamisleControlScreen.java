package me.huanmeng.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 原版 Minecraft 风格游戏内播控界面（按热键呼出，不暂停联机游戏）：
 * 全部采用原版 popup/background、widget/slot_frame、icon/music_notes、Button 与 AbstractSliderButton。
 */
public final class DreamisleControlScreen extends Screen {
	private static final Identifier POPUP_BG =
		Identifier.withDefaultNamespace("popup/background");
	private static final Identifier SLOT_FRAME =
		Identifier.withDefaultNamespace("widget/slot_frame");
	private static final Identifier MUSIC_NOTES_ICON =
		Identifier.withDefaultNamespace("icon/music_notes");

	private static final int CARD_W = 332;
	private static final int CARD_H = 216;

	private final JukeboxConfig config;
	private final DreamisleLinkClient client;
	private final CoverTextureCache coverCache;

	private int cardX;
	private int cardY;

	private ProgressSlider progressSlider;
	private VolumeSlider volumeSlider;
	private Button btnPlayToggle;
	private Button btnMode;
	private ItemStack fallbackJukeboxIcon = null;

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

		PlayerSnapshot snap = client.getSnapshot();
		int innerX = cardX + 14;
		int innerW = CARD_W - 28;

		// 进度条（原版 AbstractSliderButton）
		double initProg = (snap.durationMs() > 0L)
			? Math.max(0.0, Math.min(1.0, (double) snap.estimatedPositionMs() / snap.durationMs()))
			: 0.0;
		progressSlider = addRenderableWidget(new ProgressSlider(innerX, cardY + 100, innerW, 20, initProg));

		// 播控行：模式 / 上一曲 / 播放暂停 / 下一曲 + 右侧原版音量滑块
		int ctrlY = cardY + 126;
		btnMode = addRenderableWidget(
			Button.builder(modeLabel(snap.playMode()), b -> {
				String cur = client.getSnapshot().playMode();
				String next = switch (cur) {
					case "loop" -> "one";
					case "one" -> "shuffle";
					default -> "loop";
				};
				client.sendSetPlayMode(next);
			}).bounds(innerX, ctrlY, 44, 20).build()
		);

		addRenderableWidget(
			Button.builder(Component.literal("⏮"), b -> client.sendPrev())
				.bounds(innerX + 48, ctrlY, 28, 20)
				.build()
		);

		btnPlayToggle = addRenderableWidget(
			Button.builder(playLabel(snap.playing()), b -> client.sendToggle())
				.bounds(innerX + 80, ctrlY, 42, 20)
				.build()
		);

		addRenderableWidget(
			Button.builder(Component.literal("⏭"), b -> client.sendNext())
				.bounds(innerX + 126, ctrlY, 28, 20)
				.build()
		);

		volumeSlider = addRenderableWidget(
			new VolumeSlider(innerX + 160, ctrlY, innerW - 160, 20, snap.volume())
		);

		// HUD 选项行（5 个原版 20px 按钮均匀铺满 innerW = 304）
		int optY = cardY + 152;
		addRenderableWidget(
			Button.builder(hudToggleLabel(), b -> {
				config.hudEnabled = !config.hudEnabled;
				config.save();
				b.setMessage(hudToggleLabel());
			}).bounds(innerX, optY, 56, 20).build()
		);

		addRenderableWidget(
			Button.builder(hudPosLabel(), b -> {
				config.hudPosition = config.hudPosition.next();
				config.save();
				b.setMessage(hudPosLabel());
			}).bounds(innerX + 60, optY, 60, 20).build()
		);

		addRenderableWidget(
			Button.builder(lyricLinesLabel(), b -> {
				config.toggleLyricLines();
				config.save();
				b.setMessage(lyricLinesLabel());
			}).bounds(innerX + 124, optY, 60, 20).build()
		);

		addRenderableWidget(
			Button.builder(translationLabel(), b -> {
				config.showTranslation = !config.showTranslation;
				config.save();
				b.setMessage(translationLabel());
			}).bounds(innerX + 188, optY, 60, 20).build()
		);

		addRenderableWidget(
			Button.builder(toastLabel(), b -> {
				config.showTrackToast = !config.showTrackToast;
				config.save();
				b.setMessage(toastLabel());
			}).bounds(innerX + 252, optY, innerW - 252, 20).build()
		);

		// 原版底部操作行：「重连」+「完成」
		int footerY = cardY + CARD_H - 30;
		int totalFooterW = 86 + 8 + 116;
		int footerX = cardX + (CARD_W - totalFooterW) / 2;
		addRenderableWidget(
			Button.builder(Component.translatable("screen.dreamislejukebox.reconnect"), b -> client.reconnect())
				.bounds(footerX, footerY, 86, 20)
				.build()
		);
		addRenderableWidget(
			Button.builder(CommonComponents.GUI_DONE, b -> onClose())
				.bounds(footerX + 94, footerY, 116, 20)
				.build()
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
		if (progressSlider != null) {
			progressSlider.syncFromSnapshot(snap);
		}
		if (volumeSlider != null) {
			volumeSlider.syncFromSnapshot(snap);
		}
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		extractTransparentBackground(graphics);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		PlayerSnapshot snap = client.getSnapshot();

		// 原版 Minecraft 弹窗 9-slice 背景
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, POPUP_BG, cardX, cardY, CARD_W, CARD_H);

		// 顶部标题栏：原版音符图标 + 标题 + 连接状态
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, MUSIC_NOTES_ICON, cardX + 14, cardY + 11, 12, 12);
		graphics.text(font, this.title, cardX + 30, cardY + 13, 0xFFFFFFFF, true);

		Component statusText = snap.connected()
			? Component.translatable("screen.dreamislejukebox.status.connected", config.port)
			: Component.translatable("screen.dreamislejukebox.status.disconnected", config.port);
		int statusColor = snap.connected() ? 0xFF55FF55 : 0xFFFFAA00;
		graphics.text(font, statusText, cardX + CARD_W - 14 - font.width(statusText), cardY + 13, statusColor, true);

		// 原版风格分割线
		graphics.fill(cardX + 14, cardY + 28, cardX + CARD_W - 14, cardY + 29, 0x55FFFFFF);

		// 封面槽位（原版 widget/slot_frame）
		int slotSize = 58;
		int sx = cardX + 14;
		int sy = cardY + 35;
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_FRAME, sx, sy, slotSize, slotSize);
		if (coverCache.hasCover() && snap.connected()) {
			graphics.blit(
				CoverTextureCache.COVER_TEXTURE_ID,
				sx + 2, sy + 2, sx + slotSize - 2, sy + slotSize - 2,
				0f, 1f, 0f, 1f
			);
		} else {
			if (fallbackJukeboxIcon == null) {
				fallbackJukeboxIcon = new ItemStack(Items.JUKEBOX);
			}
			graphics.pose().pushMatrix();
			graphics.pose().translate(sx + 13, sy + 13);
			graphics.pose().scale(2.0f, 2.0f);
			graphics.item(fallbackJukeboxIcon, 0, 0);
			graphics.pose().popMatrix();
		}

		// 曲目信息与当前歌词
		int metaX = sx + slotSize + 10;
		int metaMaxW = CARD_W - (metaX - cardX) - 14;
		if (!snap.connected()) {
			String offline = Component.translatable("screen.dreamislejukebox.disconnected").getString();
			String hint = "ws://" + config.host + ":" + config.port + "/ws";
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, offline, metaMaxW), metaX, sy + 12, 0xFFFFAA00, true);
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, hint, metaMaxW), metaX, sy + 28, 0xFFA0A0A0, true);
		} else if (!snap.hasTrack()) {
			String idle = Component.translatable("screen.dreamislejukebox.idle").getString();
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, idle, metaMaxW), metaX, sy + 22, 0xFFA0A0A0, true);
		} else {
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, snap.trackTitle(), metaMaxW), metaX, sy + 5, 0xFFFFFFFF, true);
			String sub = snap.trackAlbum().isBlank()
				? snap.trackArtist()
				: snap.trackArtist() + " · " + snap.trackAlbum();
			graphics.text(font, DreamisleHudRenderer.trimToWidth(font, sub, metaMaxW), metaX, sy + 19, 0xFFA0A0A0, true);

			String lyric = snap.lyricText().isBlank() ? snap.lyricSecondText() : snap.lyricText();
			if (!lyric.isBlank()) {
				graphics.text(font, DreamisleHudRenderer.trimToWidth(font, lyric, metaMaxW), metaX, sy + 39, 0xFFFFFF55, true);
			}
		}

		// 每帧平滑更新进度滑块视觉位置（非拖动状态）
		if (progressSlider != null) {
			progressSlider.syncFromSnapshot(snap);
		}

		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
	}

	/**
	 * 原版风格可拖动进度条（继承 AbstractSliderButton，具备原版贴图、悬停高亮、点击音效与键盘微调）。
	 */
	private final class ProgressSlider extends AbstractSliderButton {
		private boolean userDragging = false;
		private long lastSentMs = 0L;

		ProgressSlider(int x, int y, int width, int height, double initialValue) {
			super(x, y, width, height, Component.empty(), initialValue);
			updateMessage();
		}

		void syncFromSnapshot(PlayerSnapshot snap) {
			this.active = snap.connected() && snap.durationMs() > 0L;
			if (!userDragging) {
				long durMs = snap.durationMs();
				long posMs = snap.estimatedPositionMs();
				this.value = (durMs > 0L) ? Math.max(0.0, Math.min(1.0, (double) posMs / durMs)) : 0.0;
				updateMessage();
			}
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			userDragging = true;
			super.onClick(event, doubleClick);
			sendCurrentSeek(true);
		}

		@Override
		protected void onDrag(MouseButtonEvent event, double dx, double dy) {
			userDragging = true;
			super.onDrag(event, dx, dy);
		}

		@Override
		public void onRelease(MouseButtonEvent event) {
			super.onRelease(event);
			if (userDragging) {
				sendCurrentSeek(true);
				userDragging = false;
			}
		}

		@Override
		protected void updateMessage() {
			PlayerSnapshot snap = client.getSnapshot();
			long durMs = snap.durationMs();
			long shownMs = (durMs > 0L) ? Math.round(durMs * this.value) : 0L;
			setMessage(Component.literal(formatTime(shownMs) + " / " + formatTime(durMs)));
		}

		@Override
		protected void applyValue() {
			sendCurrentSeek(!userDragging);
		}

		private void sendCurrentSeek(boolean force) {
			PlayerSnapshot snap = client.getSnapshot();
			if (!snap.connected() || snap.durationMs() <= 0L) return;
			long now = System.currentTimeMillis();
			if (force || now - lastSentMs >= 100L) {
				lastSentMs = now;
				client.sendSeek((snap.durationMs() / 1000.0) * this.value);
			}
		}
	}

	/**
	 * 原版风格音量滑块（与 Minecraft 音乐与声音选项页保持完全一致）。
	 */
	private final class VolumeSlider extends AbstractSliderButton {
		private boolean userDragging = false;
		private long lastSentMs = 0L;

		VolumeSlider(int x, int y, int width, int height, double initialValue) {
			super(x, y, width, height, Component.empty(), Math.max(0.0, Math.min(1.0, initialValue)));
			updateMessage();
		}

		void syncFromSnapshot(PlayerSnapshot snap) {
			this.active = snap.connected();
			if (!userDragging) {
				this.value = Math.max(0.0, Math.min(1.0, snap.volume()));
				updateMessage();
			}
		}

		@Override
		public void onClick(MouseButtonEvent event, boolean doubleClick) {
			userDragging = true;
			super.onClick(event, doubleClick);
			sendCurrentVolume(true);
		}

		@Override
		protected void onDrag(MouseButtonEvent event, double dx, double dy) {
			userDragging = true;
			super.onDrag(event, dx, dy);
		}

		@Override
		public void onRelease(MouseButtonEvent event) {
			super.onRelease(event);
			if (userDragging) {
				sendCurrentVolume(true);
				userDragging = false;
			}
		}

		@Override
		protected void updateMessage() {
			int pct = (int) Math.round(Math.max(0.0, Math.min(1.0, this.value)) * 100.0);
			setMessage(Component.translatable("screen.dreamislejukebox.volume", pct));
		}

		@Override
		protected void applyValue() {
			sendCurrentVolume(!userDragging);
		}

		private void sendCurrentVolume(boolean force) {
			long now = System.currentTimeMillis();
			if (force || now - lastSentMs >= 80L) {
				lastSentMs = now;
				client.sendSetVolume(this.value);
			}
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

	private Component lyricLinesLabel() {
		return Component.translatable(
			config.lyricLines == 4 ? "screen.dreamislejukebox.lines.4" : "screen.dreamislejukebox.lines.2"
		);
	}

	private Component translationLabel() {
		return Component.translatable(
			config.showTranslation ? "screen.dreamislejukebox.translation.on" : "screen.dreamislejukebox.translation.off"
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
