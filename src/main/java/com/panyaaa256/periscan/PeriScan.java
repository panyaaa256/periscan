package com.panyaaa256.periscan;

import com.panyaaa256.periscan.network.PeriPayloads;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.server.ServerConfig;
import com.panyaaa256.periscan.server.ServerProtocol;
import com.panyaaa256.periscan.server.ServerScanManager;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import com.panyaaa256.periscan.server.profile.ServerProfileSync;
import net.fabricmc.fabric.api.event.lifecycle.v1.CommonLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.api.ModInitializer;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs on both sides: on a dedicated server, and on the client for the
 * payload types and the integrated server of singleplayer games.
 */
public class PeriScan implements ModInitializer {
	public static final String MOD_ID = "periscan";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Payload types are registered before the handlers that receive them.
		PeriPayloads.register();
		ServerProtocol.init();
		ServerScanManager.init();
		ServerLifecycleEvents.SERVER_STARTING.register(server -> ServerConfig.load());
		ServerProfileStore.init();
		ServerProfileSync.init();
		// On the server after a data pack reload, and on the client when the server sends its tags.
		CommonLifecycleEvents.TAGS_LOADED.register((registries, client) -> ZoneScanner.tagsChanged());
	}

	/** An identifier in this mod's namespace. */
	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
