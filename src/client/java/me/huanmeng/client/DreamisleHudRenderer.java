package me.huanmeng.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/**
 * Dreamisle 风格游戏内歌词 HUD 与切歌角落气泡：
 * - 轻透暗紫墨色玻璃底 + 极细描边
 * - 支持原词 + 译文/下一句双行显示，以及逐字卡拉 OK 扫色高亮
 */
public final class DreamisleHudRenderer {
	private static final long TOAST_DURATION_MS = 4500L;
	private static final long TOAST_FADE_MS = 450L;

	private final JukeboxConfig config;
	private final DreamisleLinkClient client;
	private final CoverTextureCache coverCache;

	public DreamisleHudRenderer(
		JukeboxConfig config,
		DreamisleLinkClient client,
		CoverTextureCache coverCache
	) {
		this.config = config;
		this.client = client;
		this.coverCache = coverCache;
	}

	public void render(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft mc = Minecraft.getInstance();
		if (mc == null || mc.gui == null || mc.gui.hud.isHidden()) return;
		if (mc.gui.screen() instanceof DreamisleControlScreen) return;

		PlayerSnapshot snap = client.getSnapshot();
		if (!snap.connected()) return;

		if (config.hudEnabled) {
			renderLyricsPill(graphics, mc.font, snap);
		}
		if (config.showTrackToast) {
			renderTrackToast(graphics, mc.font, snap);
		}
	}

	private void renderLyricsPill(GuiGraphicsExtractor graphics, Font font, PlayerSnapshot snap) {
		String mainLine = snap.lyricText();
		String subLine = config.showSecondLine ? snap.lyricSecondText() : "";
		boolean usingFallbackTrack = false;

		if (mainLine == null || mainLine.isBlank()) {
			if (!snap.hasTrack()) return;
			// 无歌词时仅在播放中轻声显示歌名 · 歌手，暂停时收起不打扰画面
			if (!snap.playing()) return;
			mainLine = snap.trackTitle();
			subLine = config.showSecondLine ? snap.trackArtist() : "";
			usingFallbackTrack = true;
		}

		int sw = graphics.guiWidth();
		int sh = graphics.guiHeight();
		int maxTextW = Math.max(160, Math.min(380, sw - 48));

		String drawMain = trimToWidth(font, mainLine, maxTextW);
		String drawSub = (subLine != null && !subLine.isBlank()) ? trimToWidth(font, subLine, maxTextW) : "";

		int mainW = font.width(drawMain);
		int subW = drawSub.isEmpty() ? 0 : font.width(drawSub);
		int contentW = Math.max(mainW, subW);
		int padX = 12;
		int padY = 6;
		int lineGap = drawSub.isEmpty() ? 0 : 3;
		int boxW = contentW + padX * 2;
		int boxH = padY * 2 + font.lineHeight + (drawSub.isEmpty() ? 0 : lineGap + font.lineHeight);

		int x;
		int y;
		switch (config.hudPosition) {
			case TOP_CENTER -> {
				x = (sw - boxW) / 2;
				y = 14;
			}
			case TOP_LEFT -> {
				x = 12;
				y = 12;
			}
			case TOP_RIGHT -> {
				x = sw - boxW - 12;
				y = 12;
			}
			case BOTTOM_CENTER -> {
				x = (sw - boxW) / 2;
				y = sh - boxH - 64;
			}
			default -> {
				x = (sw - boxW) / 2;
				y = sh - boxH - 64;
			}
		}

		int bgAlpha = Math.round(Math.max(0f, Math.min(0.92f, config.hudOpacity)) * 255f);
		if (bgAlpha > 4) {
			int bgColor = (bgAlpha << 24) | 0x16101E;
			int borderAlpha = Math.min(255, Math.round(bgAlpha * 0.36f));
			int borderColor = (borderAlpha << 24) | 0xFFFFFF;
			graphics.fill(x, y, x + boxW, y + boxH, bgColor);
			graphics.outline(x, y, boxW, boxH, borderColor);
		}

		int mainX = (config.hudPosition == JukeboxConfig.HudPosition.TOP_LEFT)
			? x + padX
			: (config.hudPosition == JukeboxConfig.HudPosition.TOP_RIGHT)
				? x + boxW - padX - mainW
				: x + (boxW - mainW) / 2;
		int mainY = y + padY;

		if (!usingFallbackTrack && !snap.lyricWords().isEmpty() && drawMain.equals(mainLine)) {
			renderKaraokeLine(graphics, font, snap, mainX, mainY);
		} else {
			graphics.text(font, drawMain, mainX, mainY, 0xFFFDFBFF, true);
		}

		if (!drawSub.isEmpty()) {
			int subX = (config.hudPosition == JukeboxConfig.HudPosition.TOP_LEFT)
				? x + padX
				: (config.hudPosition == JukeboxConfig.HudPosition.TOP_RIGHT)
					? x + boxW - padX - subW
					: x + (boxW - subW) / 2;
			int subY = mainY + font.lineHeight + lineGap;
			graphics.text(font, drawSub, subX, subY, 0xFFC5BDD4, true);
		}
	}

	private void renderKaraokeLine(
		GuiGraphicsExtractor graphics,
		Font font,
		PlayerSnapshot snap,
		int startX,
		int y
	) {
		long posMs = snap.estimatedPositionMs();
		List<PlayerSnapshot.LyricWord> words = snap.lyricWords();
		int cursorX = startX;
		for (PlayerSnapshot.LyricWord w : words) {
			String txt = w.text();
			int wWidth = font.width(txt);
			if (posMs >= w.endTimeMs()) {
				graphics.text(font, txt, cursorX, y, 0xFFFFFFFF, true);
			} else if (posMs <= w.timeMs()) {
				graphics.text(font, txt, cursorX, y, 0xFF9F96B0, true);
			} else {
				// 正在扫过的字用纯白柔高亮，并用 scissor 做平滑进度切分
				float frac = (w.endTimeMs() > w.timeMs())
					? Math.max(0f, Math.min(1f, (float) (posMs - w.timeMs()) / (w.endTimeMs() - w.timeMs())))
					: 1f;
				graphics.text(font, txt, cursorX, y, 0xFF9F96B0, true);
				int splitW = Math.max(1, Math.round(wWidth * frac));
				graphics.enableScissor(cursorX, y - 2, cursorX + splitW, y + font.lineHeight + 2);
				graphics.text(font, txt, cursorX, y, 0xFFFFFFFF, true);
				graphics.disableScissor();
			}
			cursorX += wWidth;
		}
	}

	private void renderTrackToast(GuiGraphicsExtractor graphics, Font font, PlayerSnapshot snap) {
		if (!snap.hasTrack() || snap.trackChangedAtMs() <= 0L) return;
		long age = System.currentTimeMillis() - snap.trackChangedAtMs();
		if (age < 0L || age > TOAST_DURATION_MS) return;

		float alpha = 1.0f;
		if (age < TOAST_FADE_MS) {
			alpha = (float) age / TOAST_FADE_MS;
		} else if (age > TOAST_DURATION_MS - TOAST_FADE_MS) {
			alpha = (float) (TOAST_DURATION_MS - age) / TOAST_FADE_MS;
		}
		alpha = Math.max(0f, Math.min(1f, alpha));
		if (alpha <= 0.04f) return;

		int sw = graphics.guiWidth();
		int coverSize = 26;
		String title = trimToWidth(font, snap.trackTitle(), 148);
		String artist = trimToWidth(font, snap.trackArtist(), 148);
		int textW = Math.max(font.width(title), font.width(artist));
		int boxW = 10 + coverSize + 8 + textW + 12;
		int boxH = 38;
		int x = sw - boxW - 12;
		int y = (config.hudPosition == JukeboxConfig.HudPosition.TOP_RIGHT) ? 54 : 12;

		int bgA = Math.round(alpha * 185f);
		int bdA = Math.round(alpha * 48f);
		int t1A = Math.round(alpha * 255f);
		int t2A = Math.round(alpha * 190f);

		graphics.fill(x, y, x + boxW, y + boxH, (bgA << 24) | 0x181222);
		graphics.outline(x, y, boxW, boxH, (bdA << 24) | 0xFFFFFF);

		int cx = x + 8;
		int cy = y + (boxH - coverSize) / 2;
		if (coverCache.hasCover()) {
			graphics.blit(CoverTextureCache.COVER_TEXTURE_ID, cx, cy, cx + coverSize, cy + coverSize, 0f, 1f, 0f, 1f);
		} else {
			graphics.fill(cx, cy, cx + coverSize, cy + coverSize, (bgA << 24) | 0x2B2238);
			graphics.centeredText(font, "♪", cx + coverSize / 2, cy + (coverSize - font.lineHeight) / 2, (t2A << 24) | 0xFFFFFF);
		}

		int tx = cx + coverSize + 8;
		graphics.text(font, title, tx, y + 8, (t1A << 24) | 0xFFFFFF, false);
		graphics.text(font, artist, tx, y + 20, (t2A << 24) | 0xC6BED6, false);
	}

	static String trimToWidth(Font font, String text, int maxWidth) {
		if (text == null) return "";
		if (font.width(text) <= maxWidth) return text;
		String ellipsis = "…";
		int ellW = font.width(ellipsis);
		return font.plainSubstrByWidth(text, Math.max(8, maxWidth - ellW)) + ellipsis;
	}
}
