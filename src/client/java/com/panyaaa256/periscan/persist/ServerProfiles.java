package com.panyaaa256.periscan.persist;

import com.panyaaa256.periscan.network.ProfileSyncRequestPayload;
import com.panyaaa256.periscan.network.ProfileSyncResponsePayload;
import com.panyaaa256.periscan.network.ServerPeriScan;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The client side of the profiles the server keeps: sends the requests of
 * /peri add, list and download, and hands each answer to the code that asked.
 * Also remembers the names of the server's profiles for completing
 * /peri download.
 */
public final class ServerProfiles {
	private record Pending(ProfileSyncRequestPayload.Kind kind, Consumer<ProfileSyncResponsePayload> callback) {
	}

	// Only touched on the client thread: commands and the payload handler run there.
	private static final Map<Integer, Pending> PENDING = new HashMap<>();
	private static int lastRequestId;
	private static List<String> knownNames = List.of();

	private ServerProfiles() {
	}

	public static void init() {
		ClientPlayNetworking.registerGlobalReceiver(ProfileSyncResponsePayload.TYPE,
				(payload, context) -> onResponse(payload));
		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
			PENDING.clear();
			knownNames = List.of();
			// For completing /peri download; a server that denies it leaves the list empty.
			if (isAvailable()) {
				request(ProfileSyncRequestPayload.list(++lastRequestId), response -> {
				});
			}
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			PENDING.clear();
			knownNames = List.of();
		});
	}

	/** Whether the server runs PeriScan of this game's version, with profile sync. */
	public static boolean isAvailable() {
		return ServerPeriScan.canSend(ProfileSyncRequestPayload.TYPE);
	}

	/** The names of the server's profiles, as of the last list or download. */
	public static List<String> knownNames() {
		return knownNames;
	}

	public static void list(Consumer<ProfileSyncResponsePayload> callback) {
		request(ProfileSyncRequestPayload.list(++lastRequestId), callback);
	}

	public static void add(PeriProfile profile, Consumer<ProfileSyncResponsePayload> callback) {
		request(ProfileSyncRequestPayload.add(++lastRequestId, profile), callback);
	}

	public static void download(String name, Consumer<ProfileSyncResponsePayload> callback) {
		request(ProfileSyncRequestPayload.download(++lastRequestId, name), callback);
	}

	private static void request(ProfileSyncRequestPayload request, Consumer<ProfileSyncResponsePayload> callback) {
		PENDING.put(request.requestId(), new Pending(request.kind(), callback));
		ClientPlayNetworking.send(request);
	}

	private static void onResponse(ProfileSyncResponsePayload response) {
		Pending pending = PENDING.remove(response.requestId());
		if (pending == null) {
			return;
		}
		if (pending.kind() == ProfileSyncRequestPayload.Kind.LIST
				&& response.status() == ProfileSyncResponsePayload.Status.OK) {
			knownNames = response.profiles().stream().map(PeriProfile::name).toList();
		}
		pending.callback().accept(response);
	}
}
