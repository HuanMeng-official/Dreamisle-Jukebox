package me.huanmeng.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import me.huanmeng.DreamisleJukebox;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class JukeboxConfig {
	public enum HudPosition {
		TOP_LEFT,
		TOP_RIGHT;

		public HudPosition next() {
			return (this == TOP_LEFT) ? TOP_RIGHT : TOP_LEFT;
		}
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH =
		FabricLoader.getInstance().getConfigDir().resolve("dreamislejukebox.json");

	public String host = "127.0.0.1";
	public int port = 23761;
	public String token = "";
	public boolean hudEnabled = true;
	public HudPosition hudPosition = HudPosition.TOP_RIGHT;
	/** HUD 歌词行数：支持 2（双行）或 4（四行，默认） */
	public int lyricLines = 4;
	/** HUD 是否显示翻译行 */
	public boolean showTranslation = true;
	public boolean showTrackToast = true;
	/** 游戏退出时自动向 Dreamisle 发送暂停播放指令 */
	public boolean pauseOnExit = true;

	public static JukeboxConfig load() {
		if (!Files.exists(CONFIG_PATH)) {
			JukeboxConfig defaults = new JukeboxConfig();
			defaults.save();
			return defaults;
		}
		try {
			String raw = Files.readString(CONFIG_PATH, StandardCharsets.UTF_8);
			JukeboxConfig loaded = GSON.fromJson(raw, JukeboxConfig.class);
			if (loaded == null) return new JukeboxConfig();
			loaded.sanitize();
			return loaded;
		} catch (Exception e) {
			DreamisleJukebox.LOGGER.warn("Failed to read Dreamisle Jukebox config, using defaults", e);
			return new JukeboxConfig();
		}
	}

	public void sanitize() {
		if (host == null || host.isBlank()) host = "127.0.0.1";
		if (port < 1024 || port > 65535) port = 23761;
		if (token == null) token = "";
		if (hudPosition == null) hudPosition = HudPosition.TOP_RIGHT;
		lyricLines = (lyricLines == 2) ? 2 : 4;
	}

	public void toggleLyricLines() {
		lyricLines = (lyricLines == 4) ? 2 : 4;
	}

	public void save() {
		sanitize();
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			Files.writeString(CONFIG_PATH, GSON.toJson(this), StandardCharsets.UTF_8);
		} catch (IOException e) {
			DreamisleJukebox.LOGGER.warn("Failed to save Dreamisle Jukebox config", e);
		}
	}
}
