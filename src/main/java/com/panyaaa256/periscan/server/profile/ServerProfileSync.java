package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.CommandCompat;
import com.panyaaa256.periscan.network.ProfileSyncRequestPayload;
import com.panyaaa256.periscan.network.ProfileSyncResponsePayload;
import com.panyaaa256.periscan.network.ProfileSyncResponsePayload.Status;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.server.config.ServerConfig;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.time.LocalDate;
import java.util.List;

/**
 * Answers the profile requests of the clients' /peri add, list and download:
 * the server side of keeping profiles on the server. Only players with the
 * "sync" permission level of the server config are answered with profiles.
 */
public final class ServerProfileSync {
	private ServerProfileSync() {
	}

	public static void init() {
		ServerPlayNetworking.registerGlobalReceiver(ProfileSyncRequestPayload.TYPE,
				(payload, context) -> ServerPlayNetworking.send(context.player(), answer(context.server(), context.player(), payload)));
	}

	private static ProfileSyncResponsePayload answer(MinecraftServer server, ServerPlayer player, ProfileSyncRequestPayload request) {
		int id = request.requestId();
		if (!CommandCompat.hasLevel(player, ServerConfig.profiles().syncLevel())) {
			return ProfileSyncResponsePayload.of(id, Status.DENIED);
		}
		return switch (request.kind()) {
			case LIST -> new ProfileSyncResponsePayload(id, Status.OK,
					ServerProfileStore.profiles().values().stream().map(ServerProfile::area).toList());
			case DOWNLOAD -> {
				ServerProfile profile = ServerProfileStore.get(request.name());
				if (profile == null) {
					yield ProfileSyncResponsePayload.of(id, Status.NOT_FOUND);
				}
				ServerProfileStore.touch(profile.name());
				yield new ProfileSyncResponsePayload(id, Status.OK, List.of(profile.area()));
			}
			case ADD -> ProfileSyncResponsePayload.of(id, add(server, player, request.profile()));
		};
	}

	private static Status add(MinecraftServer server, ServerPlayer player, PeriProfile area) {
		if (area == null || !ServerProfileStore.isValid(server, area)) {
			return Status.INVALID;
		}
		if (ServerProfileStore.get(area.name()) != null) {
			return Status.EXISTS;
		}
		int max = ServerConfig.profiles().maxCount();
		if (max > 0 && ServerProfileStore.profiles().size() >= max) {
			return Status.FULL;
		}
		boolean saved = ServerProfileStore.put(new ServerProfile(area, LocalDate.now()));
		PeriScan.LOGGER.info("PeriScan: {} added server profile '{}': chunks ({}, {}) - ({}, {}) in {}",
				player.getName().getString(), area.name(), area.minX(), area.minZ(), area.maxX(), area.maxZ(),
				area.dimension());
		return saved ? Status.OK : Status.SAVE_FAILED;
	}

}
