package com.panyaaa256.periscan.command;

import com.panyaaa256.periscan.compat.VersionCompat;
import com.panyaaa256.periscan.persist.ProfileStore;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.network.chat.Component;

/**
 * Tells a player who joins a world where they scanned a profile before that
 * /peri scan reload scans it again. The profile stays dormant: nothing is
 * scanned until the player runs the command in the profile's dimension.
 */
public final class DormantScanNotice {
	private static boolean pending;

	private DormantScanNotice() {
	}

	/** Call after ProfileStore.init, which reads the profiles of the world joined. */
	public static void init() {
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> pending = ProfileStore.hasLastScanned());
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> pending = false);
		// The chat is ready once the player is.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (pending && client.level != null && client.player != null) {
				pending = false;
				VersionCompat.sendChat(client.player, Component.translatable("periscan.msg.region_available"));
			}
		});
	}
}
