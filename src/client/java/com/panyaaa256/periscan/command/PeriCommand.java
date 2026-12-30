package com.panyaaa256.periscan.command;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.screen.PeriScanConfigScreen;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import static com.panyaaa256.periscan.command.CommandChecks.findProfile;
import static com.panyaaa256.periscan.command.CommandChecks.rejectWithoutYacl;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * The /peri command: peri profiles (add/remove/list, and download from the
 * server; add also adds to the server when it runs PeriScan), scanning bound to them
 * (scan start/clear/reload), schematic profiles and their litematica
 * placement (schematic create/edit/place/clear/list/copy/remove) and the config
 * screen (config). This class holds the command's shape; what the subcommands
 * do is in {@link ProfileCommands}, {@link ScanControl} and
 * {@link SchematicCommands}.
 */
public final class PeriCommand {
	private PeriCommand() {
	}

	// Chunk coordinates of /peri add, limited to the chunks inside the world.
	private static final IntegerArgumentType CHUNK_COORD =
			IntegerArgumentType.integer(-PeriProfile.MAX_CHUNK_COORD, PeriProfile.MAX_CHUNK_COORD);

	public static void register() {
		// Only the complete forms have an executes(); with fewer arguments
		// brigadier fails with the vanilla "Unknown or incomplete command" error.
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				literal("peri")
						.then(literal("add")
								.then(argument("x1", CHUNK_COORD).suggests(Suggestions.CHUNK_X)
										.then(argument("z1", CHUNK_COORD).suggests(Suggestions.CHUNK_Z)
												.then(argument("x2", CHUNK_COORD).suggests(Suggestions.CHUNK_X)
														.then(argument("z2", CHUNK_COORD).suggests(Suggestions.CHUNK_Z)
																.then(argument("name", StringArgumentType.word())
																		.executes(ProfileCommands::add)))))))
						.then(literal("remove")
								.then(argument("name", StringArgumentType.word()).suggests(Suggestions.PROFILE)
										.executes(ProfileCommands::remove)))
						.then(literal("list").executes(ctx -> ProfileCommands.list(ctx.getSource())))
						.then(literal("download")
								.then(argument("name", StringArgumentType.word()).suggests(Suggestions.SERVER_PROFILE)
										.executes(ProfileCommands::download)))
						.then(literal("scan")
								.then(literal("start")
										.then(argument("name", StringArgumentType.word()).suggests(Suggestions.PROFILE)
												.executes(PeriCommand::scanStart)))
								.then(literal("clear").executes(ctx -> scanClear(ctx.getSource())))
								.then(literal("reload").executes(ctx -> scanReload(ctx.getSource()))))
						.then(literal("schematic")
								.then(literal("create")
										.then(argument("profile", StringArgumentType.word())
												.executes(SchematicCommands::create)))
								.then(literal("edit")
										.then(argument("profile", StringArgumentType.word()).suggests(Suggestions.SCHEMATIC_PROFILE)
												.executes(SchematicCommands::edit)))
								.then(literal("place")
										.then(argument("name", StringArgumentType.word()).suggests(Suggestions.PROFILE)
												.then(argument("profile", StringArgumentType.word()).suggests(Suggestions.SCHEMATIC_PROFILE)
														.executes(SchematicCommands::place))))
								.then(literal("clear")
										.then(argument("name", StringArgumentType.word()).suggests(Suggestions.PROFILE)
												.executes(SchematicCommands::clear)))
								.then(literal("list").executes(ctx -> SchematicCommands.list(ctx.getSource())))
								.then(literal("copy")
										.then(argument("from", StringArgumentType.word()).suggests(Suggestions.SCHEMATIC_PROFILE)
												.then(argument("to", StringArgumentType.word())
														.executes(SchematicCommands::copy))))
								.then(literal("remove")
										.then(argument("profile", StringArgumentType.word()).suggests(Suggestions.SCHEMATIC_PROFILE)
												.executes(SchematicCommands::remove))))
						.then(literal("config").executes(ctx -> openConfig(ctx.getSource())))));
	}

	private static int scanStart(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		PeriProfile profile = findProfile(source, StringArgumentType.getString(ctx, "name"));
		return profile != null && ScanControl.start(source.getLevel(), source::sendFeedback, source::sendError, profile)
				? 1 : 0;
	}

	private static int scanClear(FabricClientCommandSource source) {
		ScanControl.clear(source::sendFeedback);
		return 1;
	}

	private static int scanReload(FabricClientCommandSource source) {
		return ScanControl.reload(source.getLevel(), source::sendFeedback, source::sendError) ? 1 : 0;
	}

	private static int openConfig(FabricClientCommandSource source) {
		if (rejectWithoutYacl(source)) {
			return 0;
		}
		ScreenScheduler.open(() -> PeriScanConfigScreen.create(null));
		return 1;
	}
}
