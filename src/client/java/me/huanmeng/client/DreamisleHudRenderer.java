package me.huanmeng.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;

/**
 * 原版 Minecraft 风格游戏内音乐 HUD（停靠左上角或右上角，完全透明无底框）：
 * - 角落展示 96x96 旋转黑胶唱片（内嵌专辑封面，无封面时展示原版音乐唱片物品）
 * - 唱片旁以右对齐方式悬浮显示四行或双行歌词（支持逐字卡拉 OK 扫色高亮与原版文字阴影）
 */
public final class DreamisleHudRenderer {
	private static final long TRACK_BANNER_DURATION_MS = 4500L;
	private static final int MARGIN_X = 10;
	private static final int MARGIN_Y = 10;
	private static final int DISC_SIZE = 96;
	private static final int GAP = 10;
	private static final int LINE_STEP = 16;
	private static final int MAX_TEXT_WIDTH = 240;

	private record HudLine(String text, int color, boolean karaoke) {}

	private final JukeboxConfig config;
	private final DreamisleLinkClient client;
	private final CoverTextureCache coverCache;

	private float vinylAngleRad = 0f;
	private long lastFrameNano = 0L;
	private ItemStack fallbackDiscIcon = null;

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
		if (!config.hudEnabled) return;

		PlayerSnapshot snap = client.getSnapshot();
		if (!snap.connected() || !snap.hasTrack()) return;

		updateVinylRotation(snap.playing());
		renderCornerJukeboxHud(graphics, mc.font, snap);
	}

	private void updateVinylRotation(boolean playing) {
		long now = System.nanoTime();
		if (lastFrameNano != 0L && playing) {
			float dtSec = Math.min(0.1f, (now - lastFrameNano) / 1_000_000_000f);
			// 每秒约旋转 45 度（约 8 秒一圈），大尺寸黑胶观感更沉稳流畅
			vinylAngleRad = (vinylAngleRad + dtSec * 0.78f) % ((float) (Math.PI * 2.0));
		}
		lastFrameNano = now;
	}

	private void renderCornerJukeboxHud(GuiGraphicsExtractor graphics, Font font, PlayerSnapshot snap) {
		List<HudLine> lines = buildHudLines(snap);
		if (lines.isEmpty()) return;

		int sw = graphics.guiWidth();
		boolean alignRight = (config.hudPosition == JukeboxConfig.HudPosition.TOP_RIGHT);

		// 96x96 旋转黑胶唱片（完全透明悬浮）
		int discX = alignRight ? (sw - MARGIN_X - DISC_SIZE) : MARGIN_X;
		int discY = MARGIN_Y;
		renderVinylDisc(graphics, discX, discY, DISC_SIZE);

		// 计算所有行的实际渲染宽度（左上角贴唱片居左对齐，右上角贴唱片居右对齐）
		List<HudLine> prepared = new ArrayList<>(lines.size());
		int[] widths = new int[lines.size()];
		for (int i = 0; i < lines.size(); i++) {
			HudLine raw = lines.get(i);
			boolean useKaraoke = raw.karaoke() && !snap.lyricWords().isEmpty();
			if (useKaraoke && measureWordsWidth(font, snap.lyricWords()) > MAX_TEXT_WIDTH) {
				useKaraoke = false;
			}
			String trimmed = useKaraoke ? raw.text() : trimToWidth(font, raw.text(), MAX_TEXT_WIDTH);
			int w = useKaraoke ? measureWordsWidth(font, snap.lyricWords()) : font.width(trimmed);
			prepared.add(new HudLine(trimmed, raw.color(), useKaraoke));
			widths[i] = w;
		}

		int textLeft = discX + DISC_SIZE + GAP;
		int textRight = discX - GAP;

		int totalH = (prepared.size() - 1) * LINE_STEP + font.lineHeight;
		int startY = discY + (DISC_SIZE - totalH) / 2;

		for (int i = 0; i < prepared.size(); i++) {
			HudLine line = prepared.get(i);
			if (line.text().isEmpty() && !line.karaoke()) continue;
			int y = startY + i * LINE_STEP;
			int x = alignRight ? (textRight - widths[i]) : textLeft;
			if (line.karaoke()) {
				renderKaraokeLine(graphics, font, snap, x, y);
			} else {
				graphics.text(font, line.text(), x, y, line.color(), true);
			}
		}
	}

	private List<HudLine> buildHudLines(PlayerSnapshot snap) {
		List<HudLine> out = new ArrayList<>(4);
		boolean showTrackBanner =
			config.showTrackToast &&
			snap.trackChangedAtMs() > 0L &&
			(System.currentTimeMillis() - snap.trackChangedAtMs()) <= TRACK_BANNER_DURATION_MS;
		String trackBanner = "♪ " + snap.trackTitle() + (snap.trackArtist().isBlank() ? "" : " - " + snap.trackArtist());

		String cur = snap.lyricText() == null ? "" : snap.lyricText();
		boolean hasLyric = !cur.isBlank();

		if (!hasLyric) {
			out.add(new HudLine(snap.trackTitle(), 0xFFFFFFFF, false));
			if (!snap.trackArtist().isBlank()) {
				out.add(new HudLine(snap.trackArtist(), 0xFFD0D0D0, false));
			}
			if (config.lyricLines == 4 && !snap.trackAlbum().isBlank()) {
				out.add(new HudLine(snap.trackAlbum(), 0xFFA0A0A0, false));
			}
			return out;
		}

		if (config.lyricLines == 2) {
			out.add(new HudLine(cur, 0xFFFFFFFF, true));
			if (showTrackBanner) {
				out.add(new HudLine(trackBanner, 0xFFFFFF55, false));
			} else {
				String trans = config.showTranslation && snap.lyricTranslation() != null
					? snap.lyricTranslation()
					: "";
				String next = snap.lyricNextText() == null ? "" : snap.lyricNextText();
				String second;
				if (!trans.isBlank()) {
					second = trans;
				} else if (!next.isBlank()) {
					second = next;
				} else if (config.showTranslation && !snap.lyricSecondText().isBlank()) {
					second = snap.lyricSecondText();
				} else {
					second = snap.trackTitle();
				}
				out.add(new HudLine(second, 0xFFD0D0D0, false));
			}
			return out;
		}

		// 四行模式：
		// - 开启翻译且存在译文：上一句 / 当前句(卡拉OK) / 当前译文 / 下一句
		// - 关闭翻译或无译文：上一句 / 当前句(卡拉OK) / 下一句 / 下下句
		String prev = snap.lyricPrevText() == null ? "" : snap.lyricPrevText();
		String trans = config.showTranslation && snap.lyricTranslation() != null
			? snap.lyricTranslation()
			: "";
		String next = snap.lyricNextText() == null ? "" : snap.lyricNextText();
		String next2 = snap.lyricNext2Text() == null ? "" : snap.lyricNext2Text();

		// 兼容旧版未传扩展字段时，从 secondText 回退
		if (trans.isBlank() && next.isBlank() && config.showTranslation && !snap.lyricSecondText().isBlank()) {
			next = snap.lyricSecondText();
		}

		if (showTrackBanner && prev.isBlank()) {
			out.add(new HudLine(trackBanner, 0xFFFFFF55, false));
		} else {
			out.add(new HudLine(prev, 0xFF949494, false));
		}
		out.add(new HudLine(cur, 0xFFFFFFFF, true));

		if (!trans.isBlank()) {
			out.add(new HudLine(trans, 0xFFDCDCDC, false));
			out.add(new HudLine(next, 0xFF9A9A9A, false));
		} else {
			out.add(new HudLine(next, 0xFFC8C8C8, false));
			out.add(new HudLine(next2, 0xFF949494, false));
		}
		return out;
	}

	private void renderVinylDisc(GuiGraphicsExtractor graphics, int x, int y, int size) {
		if (coverCache.hasCover()) {
			float cx = x + size / 2.0f;
			float cy = y + size / 2.0f;
			graphics.pose().pushMatrix();
			graphics.pose().rotateAbout(vinylAngleRad, cx, cy);
			graphics.blit(
				CoverTextureCache.VINYL_TEXTURE_ID,
				x, y, x + size, y + size,
				0f, 1f, 0f, 1f
			);
			graphics.pose().popMatrix();
		} else {
			if (fallbackDiscIcon == null) {
				fallbackDiscIcon = new ItemStack(Items.MUSIC_DISC_CAT);
			}
			float cx = x + size / 2.0f;
			float cy = y + size / 2.0f;
			graphics.pose().pushMatrix();
			graphics.pose().rotateAbout(vinylAngleRad, cx, cy);
			graphics.pose().translate(x, y);
			graphics.pose().scale(size / 16.0f, size / 16.0f);
			graphics.item(fallbackDiscIcon, 0, 0);
			graphics.pose().popMatrix();
		}
	}

	private int measureWordsWidth(Font font, List<PlayerSnapshot.LyricWord> words) {
		int total = 0;
		for (PlayerSnapshot.LyricWord w : words) {
			total += font.width(w.text());
		}
		return total;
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
				graphics.text(font, txt, cursorX, y, 0xFFA8A8A8, true);
			} else {
				float frac = (w.endTimeMs() > w.timeMs())
					? Math.max(0f, Math.min(1f, (float) (posMs - w.timeMs()) / (w.endTimeMs() - w.timeMs())))
					: 1f;
				graphics.text(font, txt, cursorX, y, 0xFFA8A8A8, true);
				int splitW = Math.max(1, Math.round(wWidth * frac));
				graphics.enableScissor(cursorX, y - 2, cursorX + splitW, y + font.lineHeight + 2);
				graphics.text(font, txt, cursorX, y, 0xFFFFFFFF, true);
				graphics.disableScissor();
			}
			cursorX += wWidth;
		}
	}

	static String trimToWidth(Font font, String text, int maxWidth) {
		if (text == null) return "";
		if (font.width(text) <= maxWidth) return text;
		String ellipsis = "…";
		int ellW = font.width(ellipsis);
		return font.plainSubstrByWidth(text, Math.max(8, maxWidth - ellW)) + ellipsis;
	}
}
