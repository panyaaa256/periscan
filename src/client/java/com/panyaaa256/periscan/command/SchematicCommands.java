package com.panyaaa256.periscan.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.panyaaa256.periscan.integration.litematica.LitematicaIntegration;
import com.panyaaa256.periscan.integration.litematica.LitematicaIntegration.PlannedPlacement;
import com.panyaaa256.periscan.integration.litematica.LitematicaIntegration.Result;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.schematic.SchematicEntry;
import com.panyaaa256.periscan.schematic.SchematicPlanner;
import com.panyaaa256.periscan.schematic.SchematicProfile;
import com.panyaaa256.periscan.schematic.SchematicProfileStore;
import com.panyaaa256.periscan.schematic.SchematicProfileStore.UpdateResult;
import com.panyaaa256.periscan.screen.SchematicProfileScreen;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static com.panyaaa256.periscan.command.CommandChecks.findProfile;
import static com.panyaaa256.periscan.command.CommandChecks.rejectEnd;
import static com.panyaaa256.periscan.command.CommandChecks.rejectOtherDimension;
import static com.panyaaa256.periscan.command.CommandChecks.rejectWithoutLitematica;
import static com.panyaaa256.periscan.command.CommandChecks.rejectWithoutYacl;

/** /peri schematic: schematic profiles, and their litematica placements for a peri profile. */
final class SchematicCommands {
	private SchematicCommands() {
	}

	/**
	 * Creates an empty schematic profile and opens its settings screen. The
	 * profile exists from now on, even if the screen is closed without saving.
	 */
	static int create(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		// Checked first: without litematica the profile could not be filled, and
		// without YACL its settings screen could not be opened.
		if (rejectWithoutLitematica(source) || rejectWithoutYacl(source)) {
			return 0;
		}
		String schematicProfile = StringArgumentType.getString(ctx, "profile");
		if (!SchematicProfileStore.isValidName(schematicProfile)) {
			source.sendError(Component.translatable("periscan.msg.schem_profile_invalid_name", schematicProfile));
			return 0;
		}
		Path root = SchematicProfileStore.root();
		if (SchematicProfileStore.exists(root, schematicProfile)) {
			source.sendError(Component.translatable("periscan.msg.schem_profile_exists", schematicProfile));
			return 0;
		}
		SchematicProfileStore.update(root, schematicProfile, SchematicProfile.EMPTY, List.of());
		// update() only logs a failed write, so check that the profile is there.
		if (!SchematicProfileStore.exists(root, schematicProfile)) {
			source.sendError(Component.translatable("periscan.msg.schem_profile_create_failed", schematicProfile));
			return 0;
		}
		source.sendFeedback(Component.translatable("periscan.msg.schem_profile_created", schematicProfile));
		openSchematicProfileScreen(schematicProfile);
		return 1;
	}

	/** Opens the settings screen of an existing schematic profile; new ones are made with create. */
	static int edit(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		// Schematics are imported from litematica's schematics folder.
		if (rejectWithoutLitematica(source) || rejectWithoutYacl(source)) {
			return 0;
		}
		String schematicProfile = StringArgumentType.getString(ctx, "profile");
		if (!SchematicProfileStore.exists(SchematicProfileStore.root(), schematicProfile)) {
			source.sendError(Component.translatable("periscan.msg.no_schem_profile", schematicProfile));
			return 0;
		}
		openSchematicProfileScreen(schematicProfile);
		return 1;
	}

	private static void openSchematicProfileScreen(String schematicProfile) {
		Path sourceRoot = LitematicaIntegration.schematicsBaseDirectory();
		ScreenScheduler.open(() -> SchematicProfileScreen.create(null, schematicProfile, sourceRoot));
	}

	/**
	 * Creates litematica placements for the schematics of a schematic profile
	 * (see SchematicPlanner). Existing placements of the peri profile are
	 * replaced; a broken file aborts before anything is touched.
	 */
	static int place(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		if (rejectEnd(source.getLevel(), source::sendError) || rejectWithoutLitematica(source)) {
			return 0;
		}
		String name = StringArgumentType.getString(ctx, "name");
		PeriProfile profile = findProfile(source, name);
		if (profile == null || rejectOtherDimension(source.getLevel(), source::sendError, profile)) {
			return 0;
		}
		String schematicProfile = StringArgumentType.getString(ctx, "profile");
		Path root = SchematicProfileStore.root();
		if (!SchematicProfileStore.exists(root, schematicProfile)) {
			source.sendError(Component.translatable("periscan.msg.no_schem_profile", schematicProfile));
			return 0;
		}

		List<PlannedPlacement> plan = SchematicPlanner.plan(SchematicProfileStore.dir(root, schematicProfile),
				SchematicProfileStore.load(root, schematicProfile).entries(), profile);
		if (plan.isEmpty()) {
			source.sendError(Component.translatable("periscan.msg.schem_no_files", schematicProfile));
			return 0;
		}
		Result result = LitematicaIntegration.place(plan, SchematicPlanner.placementPrefix(name));
		if (result.failedFile() != null) {
			source.sendError(Component.translatable("periscan.msg.schem_load_failed", result.failedFile()));
			return 0;
		}
		source.sendFeedback(Component.translatable("periscan.msg.schem_done", name, result.created(), schematicProfile));
		if (result.removed() > 0) {
			source.sendFeedback(Component.translatable("periscan.msg.schem_replaced", result.removed()));
		}
		return 1;
	}

	/** Removes only the litematica placements made for a peri profile; both profiles are kept. */
	static int clear(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		if (rejectWithoutLitematica(source)) {
			return 0;
		}
		String name = StringArgumentType.getString(ctx, "name");
		if (findProfile(source, name) == null) {
			return 0;
		}
		int removed = LitematicaIntegration.removePlacements(SchematicPlanner.placementPrefix(name));
		if (removed > 0) {
			source.sendFeedback(Component.translatable("periscan.msg.schem_cleared", name, removed));
		} else {
			source.sendFeedback(Component.translatable("periscan.msg.schem_clear_none", name));
		}
		return 1;
	}

	static int list(FabricClientCommandSource source) {
		Path root = SchematicProfileStore.root();
		List<String> names = SchematicProfileStore.names(root);
		if (names.isEmpty()) {
			source.sendFeedback(Component.translatable("periscan.msg.no_schem_profiles"));
			return 1;
		}
		source.sendFeedback(Component.translatable("periscan.msg.schem_profile_list_header", names.size()));
		for (String name : names) {
			List<SchematicEntry> entries = SchematicProfileStore.load(root, name).entries();
			source.sendFeedback(Component.translatable("periscan.msg.schem_profile_list_entry", name, entries.size()));
		}
		return 1;
	}

	/** Duplicates a schematic profile together with its schematic copies, e.g. to reuse an overworld one for the nether. */
	static int copy(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		String from = StringArgumentType.getString(ctx, "from");
		String to = StringArgumentType.getString(ctx, "to");
		Path root = SchematicProfileStore.root();
		if (!SchematicProfileStore.exists(root, from)) {
			source.sendError(Component.translatable("periscan.msg.no_schem_profile", from));
			return 0;
		}
		if (!SchematicProfileStore.isValidName(to)) {
			source.sendError(Component.translatable("periscan.msg.schem_profile_invalid_name", to));
			return 0;
		}
		if (SchematicProfileStore.exists(root, to)) {
			source.sendError(Component.translatable("periscan.msg.schem_profile_exists", to));
			return 0;
		}
		UpdateResult result = SchematicProfileStore.copy(root, from, to);
		source.sendFeedback(Component.translatable("periscan.msg.schem_profile_copied",
				from, to, result.profile().entries().size()));
		// The profile is created anyway; tell which schematic files did not make it.
		if (!result.failedImports().isEmpty()) {
			String files = result.failedImports().stream()
					.map(path -> path.getFileName().toString())
					.collect(Collectors.joining(", "));
			source.sendError(Component.translatable("periscan.msg.schem_copy_failed",
					result.failedImports().size(), files));
		}
		return 1;
	}

	/** Deletes a schematic profile with its schematic copies; placements made from it are kept. */
	static int remove(CommandContext<FabricClientCommandSource> ctx) {
		FabricClientCommandSource source = ctx.getSource();
		String schematicProfile = StringArgumentType.getString(ctx, "profile");
		if (!SchematicProfileStore.remove(SchematicProfileStore.root(), schematicProfile)) {
			source.sendError(Component.translatable("periscan.msg.no_schem_profile", schematicProfile));
			return 0;
		}
		source.sendFeedback(Component.translatable("periscan.msg.schem_profile_removed", schematicProfile));
		return 1;
	}
}
