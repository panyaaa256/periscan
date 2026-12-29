package com.panyaaa256.periscan.command;

import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.integration.litematica.LitematicaIntegration;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.persist.ProfileStore;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * What a command needs before it can go on. Each check sends the error itself
 * and says whether to stop.
 */
final class CommandChecks {
	private CommandChecks() {
	}

	/** Peris are never built in the end; fail fast so the mistake is obvious. */
	static boolean rejectEnd(ClientLevel level, Consumer<Component> error) {
		if (level.dimension() == Level.END) {
			error.accept(Component.translatable("periscan.msg.end_not_supported"));
			return true;
		}
		return false;
	}

	/** Rejects perimeters too large to scan; see {@link PeriProfile#MAX_SIDE_CHUNKS}. */
	static boolean rejectTooLarge(Consumer<Component> error, PeriProfile profile) {
		if (profile.exceedsMaxSize()) {
			error.accept(Component.translatable("periscan.msg.region_too_large",
					profile.sideChunksX(), profile.sideChunksZ(), PeriProfile.MAX_SIDE_CHUNKS));
			return true;
		}
		return false;
	}

	/** The named profile, or null after sending the "no such profile" error. */
	static PeriProfile findProfile(FabricClientCommandSource source, String name) {
		PeriProfile profile = ProfileStore.get(name);
		if (profile == null) {
			source.sendError(Component.translatable("periscan.msg.no_profile", name));
		}
		return profile;
	}

	/** Profiles only work in the dimension they were created in. */
	static boolean rejectOtherDimension(ClientLevel level, Consumer<Component> error, PeriProfile profile) {
		if (!profile.dimension().equals(dimensionId(level))) {
			error.accept(Component.translatable("periscan.msg.wrong_dimension", profile.name(), profile.dimension()));
			return true;
		}
		return false;
	}

	static String dimensionId(ClientLevel level) {
		return level.dimension().identifier().toString();
	}

	static boolean rejectWithoutLitematica(FabricClientCommandSource source) {
		if (!LitematicaIntegration.isAvailable()) {
			source.sendError(Component.translatable("periscan.msg.litematica_missing"));
			return true;
		}
		return false;
	}

	/** The settings screens are made with YACL, which is optional. */
	static boolean rejectWithoutYacl(FabricClientCommandSource source) {
		if (!PeriScanConfig.yaclLoaded()) {
			source.sendError(Component.translatable("periscan.msg.yacl_missing"));
			return true;
		}
		return false;
	}
}
