package com.panyaaa256.periscan.server;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.compat.CommandCompat;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.server.profile.ServerProfile;
import com.panyaaa256.periscan.server.profile.ServerProfileStore;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.DimensionArgument;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.time.LocalDate;
import java.util.Map;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/**
 * The /periserver command, for game masters by default (the "manage"
 * permission of the server config): the profiles the server keeps (add/remove/list),
 * whether the server watches them (watch), the Syncmatica placement their
 * tasks verify (schematic) and reloading the server config (reload).
 * <p>
 * Named apart from the client's /peri: on a client with PeriScan, its client
 * command would take the whole /peri tree and hide the server's.
 */
public final class PeriServerCommand {
	private PeriServerCommand() {
	}

	// Chunk coordinates, limited to the chunks inside the world.
	private static final IntegerArgumentType CHUNK_COORD =
			IntegerArgumentType.integer(-PeriProfile.MAX_CHUNK_COORD, PeriProfile.MAX_CHUNK_COORD);

	// Suggest the chunk the command's entity is standing in.
	private static final SuggestionProvider<CommandSourceStack> SUGGEST_CHUNK_X = (ctx, builder) -> {
		Entity entity = ctx.getSource().getEntity();
		if (entity != null) {
			builder.suggest(ChunkPosCompat.chunkX(entity.chunkPosition()));
		}
		return builder.buildFuture();
	};
	private static final SuggestionProvider<CommandSourceStack> SUGGEST_CHUNK_Z = (ctx, builder) -> {
		Entity entity = ctx.getSource().getEntity();
		if (entity != null) {
			builder.suggest(ChunkPosCompat.chunkZ(entity.chunkPosition()));
		}
		return builder.buildFuture();
	};
	private static final SuggestionProvider<CommandSourceStack> SUGGEST_PROFILE = (ctx, builder) -> {
		for (String name : ServerProfileStore.profiles().keySet()) {
			if (name.startsWith(builder.getRemaining())) {
				builder.suggest(name);
			}
		}
		return builder.buildFuture();
	};

	public static void init() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
	}

	private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		// Only the complete forms have an executes(); with fewer arguments
		// brigadier fails with the vanilla "Unknown or incomplete command" error.
		dispatcher.register(literal("periserver")
				// Game masters by default: watching runs the commands of the server config.
				.requires(source -> CommandCompat.hasLevel(source, ServerConfig.profiles().manageLevel()))
				.then(literal("add")
						.then(argument("x1", CHUNK_COORD).suggests(SUGGEST_CHUNK_X)
								.then(argument("z1", CHUNK_COORD).suggests(SUGGEST_CHUNK_Z)
										.then(argument("x2", CHUNK_COORD).suggests(SUGGEST_CHUNK_X)
												.then(argument("z2", CHUNK_COORD).suggests(SUGGEST_CHUNK_Z)
														.then(argument("name", StringArgumentType.word())
																.executes(ctx -> add(ctx, ctx.getSource().getLevel()))
																.then(argument("dimension", DimensionArgument.dimension())
																		.executes(ctx -> add(ctx,
																				DimensionArgument.getDimension(ctx, "dimension"))))))))))
				.then(literal("remove")
						.then(profileArgument().executes(PeriServerCommand::remove)))
				.then(literal("list").executes(ctx -> list(ctx.getSource())))
				.then(literal("watch")
						.then(profileArgument()
								.then(literal("on").executes(ctx -> watch(ctx, true)))
								.then(literal("off").executes(ctx -> watch(ctx, false)))))
				.then(literal("schematic")
						.then(profileArgument()
								.then(literal("set")
										// A placement whose name has other characters than a
										// word's can be given by its UUID (see ServerProfile#isValidName).
										.then(argument("placement", StringArgumentType.word())
												.executes(PeriServerCommand::schematicSet)))
								.then(literal("clear").executes(PeriServerCommand::schematicClear))))
				.then(literal("reload").executes(ctx -> reload(ctx.getSource()))));
	}

	private static ArgumentBuilder<CommandSourceStack, ?> profileArgument() {
		return argument("name", StringArgumentType.word()).suggests(SUGGEST_PROFILE);
	}

	/**
	 * The message as a translatable component. Clients with PeriScan show it
	 * in their own language. The console, command blocks and RCON show it in
	 * English, as Fabric API loads the English of mod language files into the
	 * server's language; that English is also the fallback for clients
	 * without PeriScan.
	 */
	private static MutableComponent message(String key, Object... args) {
		return Component.translatableWithFallback(key, Language.getInstance().getOrDefault(key), args);
	}

	private static void success(CommandSourceStack source, Component message) {
		source.sendSuccess(() -> message, false);
	}

	/** Not an error: the command did what it was asked, but the user should know this. */
	private static void warning(CommandSourceStack source, MutableComponent message) {
		source.sendSuccess(() -> message.withStyle(ChatFormatting.YELLOW), false);
	}

	private static void failure(CommandSourceStack source, Component message) {
		source.sendFailure(message);
	}

	/** The named profile, or null after sending the "no such profile" error. */
	private static ServerProfile findProfile(CommandContext<CommandSourceStack> ctx) {
		String name = StringArgumentType.getString(ctx, "name");
		ServerProfile profile = ServerProfileStore.get(name);
		if (profile == null) {
			failure(ctx.getSource(), message("periscan.server.msg.no_profile", name));
		}
		return profile;
	}

	/** Saves the change, warning when it could not be written to the world folder. */
	private static void reportSave(CommandSourceStack source, boolean saved) {
		if (!saved) {
			failure(source, message("periscan.server.msg.save_failed"));
		}
	}

	private static int add(CommandContext<CommandSourceStack> ctx, ServerLevel level) throws CommandSyntaxException {
		CommandSourceStack source = ctx.getSource();
		// Peris are never built in the end; fail fast so the mistake is obvious.
		if (level.dimension() == Level.END) {
			failure(source, message("periscan.server.msg.end_not_supported"));
			return 0;
		}
		String name = StringArgumentType.getString(ctx, "name");
		if (ServerProfileStore.get(name) != null) {
			failure(source, message("periscan.msg.profile_exists", name));
			return 0;
		}
		ChunkPos a = new ChunkPos(IntegerArgumentType.getInteger(ctx, "x1"), IntegerArgumentType.getInteger(ctx, "z1"));
		ChunkPos b = new ChunkPos(IntegerArgumentType.getInteger(ctx, "x2"), IntegerArgumentType.getInteger(ctx, "z2"));
		PeriProfile area = PeriProfile.of(name, a, b, level.dimension().identifier().toString());
		if (area.exceedsMaxSize()) {
			failure(source, message("periscan.msg.region_too_large",
					area.sideChunksX(), area.sideChunksZ(), PeriProfile.MAX_SIDE_CHUNKS));
			return 0;
		}
		boolean saved = ServerProfileStore.put(new ServerProfile(area, false, null, LocalDate.now()));
		PeriScan.LOGGER.info("PeriScan: {} added server profile '{}': chunks ({}, {}) - ({}, {}) in {}",
				source.getTextName(), name, area.minX(), area.minZ(), area.maxX(), area.maxZ(), area.dimension());
		success(source, message("periscan.server.msg.profile_added",
				name, area.sizeBlocksX(), area.sizeBlocksZ(), area.dimension()));
		reportSave(source, saved);
		return 1;
	}

	private static int remove(CommandContext<CommandSourceStack> ctx) {
		ServerProfile profile = findProfile(ctx);
		if (profile == null) {
			return 0;
		}
		boolean saved = ServerProfileStore.remove(profile.name());
		PeriScan.LOGGER.info("PeriScan: {} removed server profile '{}'", ctx.getSource().getTextName(), profile.name());
		success(ctx.getSource(), message("periscan.msg.profile_removed", profile.name()));
		reportSave(ctx.getSource(), saved);
		return 1;
	}

	private static int list(CommandSourceStack source) {
		Map<String, ServerProfile> profiles = ServerProfileStore.profiles();
		if (profiles.isEmpty()) {
			success(source, message("periscan.server.msg.no_profiles"));
			return 1;
		}
		success(source, message("periscan.msg.profile_list_header", profiles.size()));
		for (ServerProfile profile : profiles.values()) {
			PeriProfile area = profile.area();
			success(source, message("periscan.server.msg.profile_list_entry",
					area.name(), area.minX(), area.minZ(), area.maxX(), area.maxZ(),
					area.sizeBlocksX(), area.sizeBlocksZ(), area.dimension(),
					message(profile.watch() ? "periscan.server.msg.watch_on" : "periscan.server.msg.watch_off"),
					profile.schematic() != null
							? profile.schematic() : message("periscan.server.msg.schematic_none")));
		}
		return 1;
	}

	private static int watch(CommandContext<CommandSourceStack> ctx, boolean enabled) {
		ServerProfile profile = findProfile(ctx);
		if (profile == null) {
			return 0;
		}
		boolean saved = ServerProfileStore.put(profile.withWatch(enabled).withLastUsed(LocalDate.now()));
		PeriScan.LOGGER.info("PeriScan: {} turned watching of server profile '{}' {}",
				ctx.getSource().getTextName(), profile.name(), enabled ? "on" : "off");
		success(ctx.getSource(), message(enabled
				? "periscan.server.msg.watch_enabled" : "periscan.server.msg.watch_disabled", profile.name()));
		reportSave(ctx.getSource(), saved);
		if (enabled) {
			// Allowed, but TNT and obsidian in the overlap fire the tasks of both.
			for (ServerProfile other : ServerProfileStore.profiles().values()) {
				if (other.watch() && !other.name().equals(profile.name()) && overlaps(profile.area(), other.area())) {
					warning(ctx.getSource(), message("periscan.server.msg.watch_overlap",
							profile.name(), other.name()));
				}
			}
		}
		return 1;
	}

	private static boolean overlaps(PeriProfile a, PeriProfile b) {
		return a.dimension().equals(b.dimension())
				&& a.minX() <= b.maxX() && b.minX() <= a.maxX()
				&& a.minZ() <= b.maxZ() && b.minZ() <= a.maxZ();
	}

	private static int schematicSet(CommandContext<CommandSourceStack> ctx) {
		ServerProfile profile = findProfile(ctx);
		if (profile == null) {
			return 0;
		}
		String placement = StringArgumentType.getString(ctx, "placement");
		boolean saved = ServerProfileStore.put(profile.withSchematic(placement).withLastUsed(LocalDate.now()));
		PeriScan.LOGGER.info("PeriScan: {} set the schematic of server profile '{}' to the Syncmatica placement '{}'",
				ctx.getSource().getTextName(), profile.name(), placement);
		success(ctx.getSource(), message("periscan.server.msg.schematic_set", profile.name(), placement));
		reportSave(ctx.getSource(), saved);
		return 1;
	}

	private static int schematicClear(CommandContext<CommandSourceStack> ctx) {
		ServerProfile profile = findProfile(ctx);
		if (profile == null) {
			return 0;
		}
		boolean saved = ServerProfileStore.put(profile.withSchematic(null).withLastUsed(LocalDate.now()));
		PeriScan.LOGGER.info("PeriScan: {} cleared the schematic of server profile '{}'",
				ctx.getSource().getTextName(), profile.name());
		success(ctx.getSource(), message("periscan.server.msg.schematic_cleared", profile.name()));
		reportSave(ctx.getSource(), saved);
		return 1;
	}

	private static int reload(CommandSourceStack source) {
		ServerConfig.LoadResult result = ServerConfig.load();
		if (!result.read()) {
			failure(source, message("periscan.server.msg.reload_failed", ServerConfig.file().toString()));
			return 0;
		}
		success(source, message("periscan.server.msg.reloaded"));
		// The permission levels may have changed: resend who may run /periserver.
		for (ServerPlayer player : source.getServer().getPlayerList().getPlayers()) {
			source.getServer().getCommands().sendCommands(player);
		}
		for (String warning : result.warnings()) {
			// The problems are in English, as in the server log.
			failure(source, message("periscan.server.msg.config_problem", warning));
		}
		return 1;
	}
}
