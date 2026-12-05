package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.CommandCompat;
import com.panyaaa256.periscan.network.ProfileSyncRequestPayload;
import com.panyaaa256.periscan.network.ProfileSyncResponsePayload;
import com.panyaaa256.periscan.network.ProfileSyncResponsePayload.Entry;
import com.panyaaa256.periscan.network.ProfileSyncResponsePayload.Status;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.server.ServerConfig;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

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
					ServerProfileStore.profiles().values().stream().map(ServerProfileSync::entry).toList());
			case DOWNLOAD -> {
				ServerProfile profile = ServerProfileStore.get(request.name());
				if (profile == null) {
					yield ProfileSyncResponsePayload.of(id, Status.NOT_FOUND);
				}
				ServerProfileStore.touch(profile.name());
				yield new ProfileSyncResponsePayload(id, Status.OK, List.of(entry(profile)));
			}
			case ADD -> ProfileSyncResponsePayload.of(id, add(server, player, request.profile()));
		};
	}

	private static Status add(MinecraftServer server, ServerPlayer player, PeriProfile area) {
		if (area == null || !isValid(server, area)) {
			return Status.INVALID;
		}
		if (ServerProfileStore.get(area.name()) != null) {
			return Status.EXISTS;
		}
		int max = ServerConfig.profiles().maxCount();
		if (max > 0 && ServerProfileStore.profiles().size() >= max) {
			return Status.FULL;
		}
		boolean saved = ServerProfileStore.put(new ServerProfile(area, false, null, LocalDate.now()));
		PeriScan.LOGGER.info("PeriScan: {} added server profile '{}': chunks ({}, {}) - ({}, {}) in {}",
				player.getName().getString(), area.name(), area.minX(), area.minZ(), area.maxX(), area.maxZ(),
				area.dimension());
		return saved ? Status.OK : Status.SAVE_FAILED;
	}

	/** The checks of /periserver add, as the client is not trusted to have made them. */
	private static boolean isValid(MinecraftServer server, PeriProfile area) {
		if (!ServerProfile.isValidName(area.name()) || area.minX() > area.maxX() || area.minZ() > area.maxZ()
				|| Math.abs((long) area.minX()) > PeriProfile.MAX_CHUNK_COORD
				|| Math.abs((long) area.minZ()) > PeriProfile.MAX_CHUNK_COORD
				|| Math.abs((long) area.maxX()) > PeriProfile.MAX_CHUNK_COORD
				|| Math.abs((long) area.maxZ()) > PeriProfile.MAX_CHUNK_COORD
				|| area.exceedsMaxSize()) {
			return false;
		}
		for (ServerLevel level : server.getAllLevels()) {
			if (level.dimension().identifier().toString().equals(area.dimension())) {
				return level.dimension() != Level.END;
			}
		}
		return false;
	}

	private static Entry entry(ServerProfile profile) {
		return new Entry(profile.area(), profile.watch(), profile.schematic());
	}
}
