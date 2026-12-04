package me.huanmeng.client;

import com.mojang.blaze3d.platform.NativeImage;
import me.huanmeng.DreamisleJukebox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.Base64;
import java.util.Objects;

/**
 * 异步解码来自 Dreamisle Link 的 96x96 PNG 封面，
 * 同时生成两张动态纹理并在渲染线程安全注册：
 * 1) COVER_TEXTURE_ID：原始方形封面（用于播控界面的原版槽位展示）
 * 2) VINYL_TEXTURE_ID：带封面圆标的原版像素风黑胶唱片（用于 HUD 角落旋转展示）
 */
public final class CoverTextureCache {
	public static final Identifier COVER_TEXTURE_ID = DreamisleJukebox.id("dynamic/cover");
	public static final Identifier VINYL_TEXTURE_ID = DreamisleJukebox.id("dynamic/vinyl");

	private static final int VINYL_SIZE = 192;

	private volatile boolean hasCover = false;
	private volatile String lastKey = "";
	private DynamicTexture activeCoverTexture = null;
	private DynamicTexture activeVinylTexture = null;

	public boolean hasCover() {
		return hasCover;
	}

	public void clear() {
		lastKey = "";
		hasCover = false;
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) return;
		mc.execute(() -> {
			if (activeCoverTexture != null) {
				try {
					mc.getTextureManager().release(COVER_TEXTURE_ID);
				} catch (Exception ignored) {
				}
				activeCoverTexture = null;
			}
			if (activeVinylTexture != null) {
				try {
					mc.getTextureManager().release(VINYL_TEXTURE_ID);
				} catch (Exception ignored) {
				}
				activeVinylTexture = null;
			}
		});
	}

	/**
	 * 可在后台 WebSocket 线程调用：解码 PNG 并合成圆形黑胶纹理，随后切回主渲染线程上传。
	 */
	public void updateFromPngBase64(String trackUri, String pngBase64) {
		if (pngBase64 == null || pngBase64.isBlank()) {
			clear();
			return;
		}
		String key = Objects.toString(trackUri, "") + "#" + pngBase64.hashCode() + ":" + pngBase64.length();
		if (key.equals(lastKey) && hasCover) return;

		NativeImage decoded;
		try {
			byte[] bytes = Base64.getDecoder().decode(pngBase64);
			decoded = NativeImage.read(bytes);
		} catch (Exception e) {
			DreamisleJukebox.LOGGER.warn("Failed to decode Dreamisle cover PNG", e);
			return;
		}

		NativeImage vinyl = buildVinylImage(decoded);

		Minecraft mc = Minecraft.getInstance();
		if (mc == null) {
			decoded.close();
			vinyl.close();
			return;
		}

		lastKey = key;
		mc.execute(() -> {
			try {
				DynamicTexture nextCover = new DynamicTexture(() -> "dreamislejukebox_cover", decoded);
				DynamicTexture nextVinyl = new DynamicTexture(() -> "dreamislejukebox_vinyl", vinyl);
				// TextureManager.register 会自动安全关闭并替换同 ID 的旧纹理
				mc.getTextureManager().register(COVER_TEXTURE_ID, nextCover);
				mc.getTextureManager().register(VINYL_TEXTURE_ID, nextVinyl);
				activeCoverTexture = nextCover;
				activeVinylTexture = nextVinyl;
				hasCover = true;
			} catch (Exception e) {
				decoded.close();
				vinyl.close();
				DreamisleJukebox.LOGGER.warn("Failed to upload Dreamisle cover texture", e);
			}
		});
	}

	/**
	 * 基于封面原图在 CPU 侧合成 192x192 高清黑胶唱片（圆形外盘 + 音槽光泽 + 居中专辑圆标 + 唱片孔），
	 * 在 96x96 HUD 尺寸下依然边缘锐利清晰。
	 */
	private static NativeImage buildVinylImage(NativeImage cover) {
		NativeImage out = new NativeImage(VINYL_SIZE, VINYL_SIZE, true);
		int cw = Math.max(1, cover.getWidth());
		int ch = Math.max(1, cover.getHeight());
		double center = (VINYL_SIZE - 1) / 2.0;

		double outerR = 94.5;
		double rimInnerR = 90.0;
		double labelOuterR = 54.0;
		double labelRingR = 51.0;
		double holeRingR = 12.0;
		double holeInnerR = 8.0;

		for (int y = 0; y < VINYL_SIZE; y++) {
			double dy = y - center;
			for (int x = 0; x < VINYL_SIZE; x++) {
				double dx = x - center;
				double dist = Math.hypot(dx, dy);
				if (dist > outerR) {
					out.setPixel(x, y, 0x00000000);
					continue;
				}
				if (dist <= holeInnerR) {
					out.setPixel(x, y, 0xCC121212);
					continue;
				}
				if (dist <= holeRingR) {
					out.setPixel(x, y, 0xFF2B2B2B);
					continue;
				}
				if (dist <= labelRingR) {
					double u = (dx / labelRingR) * 0.5 + 0.5;
					double v = (dy / labelRingR) * 0.5 + 0.5;
					int sx = Math.max(0, Math.min(cw - 1, (int) Math.floor(u * cw)));
					int sy = Math.max(0, Math.min(ch - 1, (int) Math.floor(v * ch)));
					int pixel = cover.getPixel(sx, sy);
					out.setPixel(x, y, (pixel & 0x00FFFFFF) | 0xFF000000);
					continue;
				}
				if (dist <= labelOuterR) {
					out.setPixel(x, y, 0xFF0E0E0E);
					continue;
				}
				if (dist >= rimInnerR) {
					out.setPixel(x, y, 0xFF0B0B0B);
					continue;
				}

				int groove = (((int) Math.floor(dist) / 2) % 3 == 0) ? 0x24 : 0x16;
				double angle = Math.atan2(dy, dx);
				double sheen = Math.pow(Math.abs(Math.sin(angle - Math.PI / 4.0)), 6.0);
				int lum = Math.min(0x48, groove + (int) Math.round(sheen * 26.0));
				int argb = 0xFF000000 | (lum << 16) | (lum << 8) | lum;
				out.setPixel(x, y, argb);
			}
		}
		return out;
	}
}
