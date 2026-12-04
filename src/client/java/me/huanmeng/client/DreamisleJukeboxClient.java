package me.huanmeng.client;

import com.mojang.blaze3d.platform.InputConstants;
import me.huanmeng.DreamisleJukebox;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;

public class DreamisleJukeboxClient implements ClientModInitializer {
	private static final KeyMapping.Category KEY_CATEGORY =
		KeyMapping.Category.register(DreamisleJukebox.id("controls"));

	private JukeboxConfig config;
	private CoverTextureCache coverCache;
	private DreamisleLinkClient linkClient;
	private DreamisleHudRenderer hudRenderer;

	private KeyMapping keyOpenPanel;
	private KeyMapping keyTogglePlay;
	private KeyMapping keyPrevTrack;
	private KeyMapping keyNextTrack;
	private KeyMapping keyToggleHud;

	@Override
	public void onInitializeClient() {
		config = JukeboxConfig.load();
		coverCache = new CoverTextureCache();
		linkClient = new DreamisleLinkClient(config, coverCache);
		hudRenderer = new DreamisleHudRenderer(config, linkClient, coverCache);

		keyOpenPanel = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.dreamislejukebox.open_panel", InputConstants.Type.KEYBOARD, InputConstants.KEY_M, KEY_CATEGORY)
		);
		keyToggleHud = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.dreamislejukebox.toggle_hud", InputConstants.Type.KEYBOARD, InputConstants.KEY_F8, KEY_CATEGORY)
		);
		keyTogglePlay = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.dreamislejukebox.toggle_play", InputConstants.Type.KEYBOARD, InputConstants.KEY_NUMPAD5, KEY_CATEGORY)
		);
		keyPrevTrack = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.dreamislejukebox.prev_track", InputConstants.Type.KEYBOARD, InputConstants.KEY_NUMPAD4, KEY_CATEGORY)
		);
		keyNextTrack = KeyMappingHelper.registerKeyMapping(
			new KeyMapping("key.dreamislejukebox.next_track", InputConstants.Type.KEYBOARD, InputConstants.KEY_NUMPAD6, KEY_CATEGORY)
		);

		HudElementRegistry.attachElementAfter(
			VanillaHudElements.CHAT,
			DreamisleJukebox.id("lyrics_hud"),
			hudRenderer::render
		);

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			while (keyOpenPanel.consumeClick()) {
				if (mc.gui.screen() instanceof DreamisleControlScreen) {
					mc.gui.setScreen(null);
				} else {
					mc.gui.setScreen(new DreamisleControlScreen(config, linkClient, coverCache));
				}
			}
			while (keyToggleHud.consumeClick()) {
				config.hudEnabled = !config.hudEnabled;
				config.save();
			}
			while (keyTogglePlay.consumeClick()) {
				linkClient.sendToggle();
			}
			while (keyPrevTrack.consumeClick()) {
				linkClient.sendPrev();
			}
			while (keyNextTrack.consumeClick()) {
				linkClient.sendNext();
			}
		});

		ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> linkClient.shutdown(config.pauseOnExit));
		linkClient.start();
	}
}
