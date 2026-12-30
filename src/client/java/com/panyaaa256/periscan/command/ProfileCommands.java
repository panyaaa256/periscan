package com.panyaaa256.periscan.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.panyaaa256.periscan.integration.litematica.LitematicaIntegration;
import com.panyaaa256.periscan.network.ProfileSyncResponsePayload;
import com.panyaaa256.periscan.network.ServerProfiles;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.persist.ProfileStore;
import com.panyaaa256.periscan.scan.ScanManager;
import com.panyaaa256.periscan.schematic.SchematicPlanner;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;

import java.util.Map;

import static com.panyaaa256.periscan.command.CommandChecks.dimensionId;
import static com.panyaaa256.periscan.command.CommandChecks.findProfile;
import static com.panyaaa256.periscan.command.CommandChecks.rejectEnd;
import static com.panyaaa256.periscan.command.CommandChecks.rejectTooLarge;

/** /peri add, remove, list and download: the profiles of this client and those the server keeps. */
final class ProfileCommands {
	private ProfileCommands() {
	}

	static int add(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		if (rejectEnd(source.getLevel(), source::sendError)) {
			return 0;
		}
		String name = StringArgumentType.getString(ctx, "name");
		if (ProfileStore.get(name) != null) {
			source.sendError(Component.translatable("periscan.msg.profile_exists", name));
			return 0;
		}
		ChunkPos a = new ChunkPos(IntegerArgumentType.getInteger(ctx, "x1"), IntegerArgumentType.getInteger(ctx, "z1"));
		ChunkPos b = new ChunkPos(IntegerArgumentType.getInteger(ctx, "x2"), IntegerArgumentType.getInteger(ctx, "z2"));
		// The profile is bound to the dimension the command was run in.
		PeriProfile profile = PeriProfile.of(name, a, b, dimensionId(source.getLevel()));
		if (rejectTooLarge(source::sendError, profile)) {
			return 0;
		}
		ProfileStore.put(profile);
		source.sendFeedback(Component.translatable("periscan.msg.profile_added",
				name, profile.sizeBlocksX(), profile.sizeBlocksZ()));
		if (ServerProfiles.isAvailable()) {
			ServerProfiles.add(profile, response -> reportServerAdd(source, name, response.status()));
		}
		return 1;
	}

	/**
	 * The server's side of /peri add. The client's profile is kept whatever the
	 * server says; a server that does not let the player add profiles stays quiet.
	 */
	private static void reportServerAdd(FabricClientCommandSource source, String name,
			ProfileSyncResponsePayload.Status status) {
		switch (status) {
			case OK -> source.sendFeedback(Component.translatable("periscan.msg.server_profile_added", name));
			case EXISTS -> source.sendFeedback(warning(Component.translatable("periscan.msg.server_profile_exists", name)));
			case INVALID -> source.sendFeedback(warning(Component.translatable("periscan.msg.server_profile_invalid", name)));
			case FULL -> source.sendFeedback(warning(Component.translatable("periscan.msg.server_profiles_full", name)));
			case SAVE_FAILED -> source.sendFeedback(warning(Component.translatable("periscan.msg.server_save_failed")));
			default -> {
			}
		}
	}

	static int download(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		String name = StringArgumentType.getString(ctx, "name");
		if (!ServerProfiles.isAvailable()) {
			source.sendError(Component.translatable("periscan.msg.server_sync_unavailable"));
			return 0;
		}
		// Names stay unique: the client's profile of that name is not replaced.
		if (ProfileStore.get(name) != null) {
			source.sendError(Component.translatable("periscan.msg.profile_exists", name));
			return 0;
		}
		ServerProfiles.download(name, response -> {
			switch (response.status()) {
				case OK -> {
					if (!response.profiles().isEmpty()) {
						addDownloaded(source, response.profiles().get(0));
					}
				}
				case NOT_FOUND -> source.sendError(Component.translatable("periscan.msg.server_no_profile", name));
				case DENIED -> source.sendError(Component.translatable("periscan.msg.server_sync_denied"));
				default -> source.sendError(Component.translatable("periscan.msg.server_sync_failed"));
			}
		});
		return 1;
	}

	private static void addDownloaded(FabricClientCommandSource source, PeriProfile profile) {
		// Checked again: the answer comes some time after the command.
		if (ProfileStore.get(profile.name()) != null) {
			source.sendError(Component.translatable("periscan.msg.profile_exists", profile.name()));
			return;
		}
		if (rejectTooLarge(source::sendError, profile)) {
			return;
		}
		ProfileStore.put(profile);
		source.sendFeedback(Component.translatable("periscan.msg.profile_downloaded",
				profile.name(), profile.sizeBlocksX(), profile.sizeBlocksZ(), profile.dimension()));
	}

	private static Component warning(Component message) {
		return Component.empty().append(message).withStyle(ChatFormatting.YELLOW);
	}

	private static Component section(String key) {
		return Component.translatable(key).withStyle(ChatFormatting.GOLD);
	}

	static int remove(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		String name = StringArgumentType.getString(ctx, "name");
		if (findProfile(source, name) == null) {
			return 0;
		}
		if (name.equals(ProfileStore.lastScanned())) {
			ScanManager.INSTANCE.deactivate();
		}
		ProfileStore.remove(name);
		source.sendFeedback(Component.translatable("periscan.msg.profile_removed", name));
		if (LitematicaIntegration.isAvailable()) {
			int removed = LitematicaIntegration.removePlacements(SchematicPlanner.placementPrefix(name));
			if (removed > 0) {
				source.sendFeedback(Component.translatable("periscan.msg.placements_removed", removed));
			}
		}
		return 1;
	}

	static int list(FabricClientCommandSource source) {
		boolean server = ServerProfiles.isAvailable();
		if (server) {
			source.sendFeedback(section("periscan.msg.profile_list_client"));
		}
		listClient(source);
		if (server) {
			ServerProfiles.list(response -> listServer(source, response));
		}
		return 1;
	}

	private static void listServer(FabricClientCommandSource source, ProfileSyncResponsePayload response) {
		source.sendFeedback(section("periscan.msg.profile_list_server"));
		if (response.status() == ProfileSyncResponsePayload.Status.DENIED) {
			source.sendFeedback(Component.translatable("periscan.msg.server_sync_denied"));
			return;
		}
		if (response.profiles().isEmpty()) {
			source.sendFeedback(Component.translatable("periscan.msg.no_server_profiles"));
			return;
		}
		Map<String, PeriProfile> local = ProfileStore.profiles();
		source.sendFeedback(Component.translatable("periscan.msg.profile_list_header", response.profiles().size()));
		for (PeriProfile p : response.profiles()) {
			Component line = Component.translatable("periscan.msg.profile_list_entry",
					p.name(), p.minX(), p.minZ(), p.maxX(), p.maxZ(), p.sizeBlocksX(), p.sizeBlocksZ(), p.dimension());
			PeriProfile mine = local.get(p.name());
			if (mine != null && sameArea(mine, p)) {
				line = Component.empty().append(line).append(Component.translatable("periscan.msg.profile_list_on_client"));
			}
			source.sendFeedback(line);
		}
	}

	private static boolean sameArea(PeriProfile a, PeriProfile b) {
		return a.dimension().equals(b.dimension()) && a.minX() == b.minX() && a.minZ() == b.minZ()
				&& a.maxX() == b.maxX() && a.maxZ() == b.maxZ();
	}

	private static void listClient(FabricClientCommandSource source) {
		Map<String, PeriProfile> profiles = ProfileStore.profiles();
		if (profiles.isEmpty()) {
			source.sendFeedback(Component.translatable("periscan.msg.no_profiles"));
			return;
		}
		String last = ProfileStore.lastScanned();
		source.sendFeedback(Component.translatable("periscan.msg.profile_list_header", profiles.size()));
		for (PeriProfile profile : profiles.values()) {
			Component line = Component.translatable("periscan.msg.profile_list_entry",
					profile.name(), profile.minX(), profile.minZ(), profile.maxX(), profile.maxZ(),
					profile.sizeBlocksX(), profile.sizeBlocksZ(), profile.dimension());
			if (profile.name().equals(last)) {
				line = Component.empty().append(line)
						.append(Component.translatable("periscan.msg.profile_list_active"));
			}
			source.sendFeedback(line);
		}
	}
}
