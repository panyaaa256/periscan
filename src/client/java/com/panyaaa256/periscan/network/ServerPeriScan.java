package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.compat.VersionCompat;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * The server's PeriScan, as far as this game uses it: the version of its
 * payloads, which the server tells while the connection is configured (see
 * {@link ProtocolPayload}). PeriScan's play payloads only go to a server of
 * this game's version; with any other, this game scans by itself and keeps
 * its profiles to itself, and the chat says why once the player joins.
 */
public final class ServerPeriScan {
	// The server did not tell: it has no PeriScan, or one from before the versions.
	private static final int UNKNOWN = -1;

	// Set on netty's event loop while configuring, read on the client thread.
	private static volatile int version = UNKNOWN;
	private static boolean mismatchNoticePending;

	private ServerPeriScan() {
	}

	public static void init() {
		ClientConfigurationConnectionEvents.INIT.register((listener, client) -> version = UNKNOWN);
		ClientConfigurationNetworking.registerGlobalReceiver(ProtocolPayload.TYPE,
				(payload, context) -> version = payload.version());
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
				// A server sending none of PeriScan's payloads has no PeriScan at all.
				mismatchNoticePending = !compatible() && (version != UNKNOWN
						|| ClientPlayNetworking.canSend(ScanStartPayload.TYPE)));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			version = UNKNOWN;
			mismatchNoticePending = false;
		});
		// The chat is ready once the player is.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (mismatchNoticePending && client.player != null) {
				mismatchNoticePending = false;
				VersionCompat.sendChat(client.player, Component.translatable("periscan.msg.server_version_mismatch")
						.withStyle(ChatFormatting.YELLOW));
			}
		});
	}

	/** Whether the server's PeriScan speaks this game's payloads. */
	public static boolean compatible() {
		return version == ProtocolPayload.VERSION;
	}

	/**
	 * Whether the payload can go to the server: its PeriScan speaks this game's
	 * payloads, and takes this one (it may leave some features out).
	 */
	public static boolean canSend(CustomPacketPayload.Type<?> type) {
		return compatible() && ClientPlayNetworking.canSend(type);
	}
}
