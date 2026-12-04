package me.huanmeng.client;

import com.mojang.blaze3d.platform.NativeImage;
import me.huanmeng.DreamisleJukebox;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.util.Base64;
import java.util.Objects;

/**
 * 异步解码来自 Dreamisle Link 的 96x96 PNG 封面，并在渲染线程安全注册为 DynamicTexture。
 */
public final class CoverTextureCache {
	public static final Identifier COVER_TEXTURE_ID = DreamisleJukebox.id("dynamic/cover");

	private volatile boolean hasCover = false;
	private volatile String lastKey = "";
	private DynamicTexture activeTexture = null;

	public boolean hasCover() {
		return hasCover;
	}

	public void clear() {
		lastKey = "";
		hasCover = false;
		Minecraft mc = Minecraft.getInstance();
		if (mc == null) return;
		mc.execute(() -> {
			if (activeTexture != null) {
				try {
					mc.getTextureManager().release(COVER_TEXTURE_ID);
				} catch (Exception ignored) {
				}
				try {
					activeTexture.close();
				} catch (Exception ignored) {
				}
				activeTexture = null;
			}
		});
	}

	/**
	 * 可在后台 WebSocket 线程调用：解码 PNG 字节后切回主渲染线程上传纹理，避免卡顿。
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
			DreamisleJukebox.LOGGER.debug("Failed to decode Dreamisle cover PNG", e);
			return;
		}

		Minecraft mc = Minecraft.getInstance();
		if (mc == null) {
			decoded.close();
			return;
		}

		lastKey = key;
		mc.execute(() -> {
			try {
				DynamicTexture prev = activeTexture;
				DynamicTexture next = new DynamicTexture(() -> "dreamislejukebox_cover", decoded);
				mc.getTextureManager().register(COVER_TEXTURE_ID, next);
				activeTexture = next;
				hasCover = true;
				if (prev != null) {
					prev.close();
				}
			} catch (Exception e) {
				decoded.close();
				DreamisleJukebox.LOGGER.warn("Failed to upload Dreamisle cover texture", e);
			}
		});
	}
}
