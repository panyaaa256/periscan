package com.panyaaa256.periscan.command;

import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.persist.PeriProfile;
import com.panyaaa256.periscan.persist.ProfileStore;
import com.panyaaa256.periscan.scan.ScanManager;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

import static com.panyaaa256.periscan.command.CommandChecks.rejectEnd;
import static com.panyaaa256.periscan.command.CommandChecks.rejectOtherDimension;
import static com.panyaaa256.periscan.command.CommandChecks.rejectTooLarge;

/**
 * Starting and ending the scan of a profile, for the /peri scan commands and
 * the keys (see PeriKeybinds), which have no command source: the messages go to
 * the given consumers.
 */
final class ScanControl {
	private ScanControl() {
	}

	/** /peri scan start: scans the profile, which is the one reload scans from now on. Returns false after sending an error. */
	static boolean start(ClientLevel level, Consumer<Component> feedback, Consumer<Component> error, PeriProfile profile) {
		if (!activate(level, feedback, error, profile)) {
			return false;
		}
		ProfileStore.setLastScanned(profile.name());
		feedback.accept(Component.translatable("periscan.msg.scan_started",
				profile.name(), profile.sizeBlocksX(), profile.sizeBlocksZ()));
		return true;
	}

	/** /peri scan clear. */
	static void clear(Consumer<Component> feedback) {
		ScanManager.INSTANCE.deactivate();
		ProfileStore.clearLastScanned();
		feedback.accept(Component.translatable("periscan.msg.cleared"));
	}

	/** /peri scan reload. */
	static boolean reload(ClientLevel level, Consumer<Component> feedback, Consumer<Component> error) {
		String last = ProfileStore.lastScanned();
		PeriProfile profile = last == null ? null : ProfileStore.get(last);
		if (profile == null) {
			error.accept(Component.translatable("periscan.msg.no_last_profile"));
			return false;
		}
		// Also starts scanning for a profile restored on login (kept dormant until now).
		if (activate(level, feedback, error, profile)) {
			feedback.accept(Component.translatable("periscan.msg.reloaded", profile.name()));
			return true;
		}
		return false;
	}

	/**
	 * Shared validation (zones enabled, right dimension) and activation for
	 * scan start / reload. Returns false after sending an error.
	 */
	private static boolean activate(ClientLevel level, Consumer<Component> feedback, Consumer<Component> error,
			PeriProfile profile) {
		if (rejectEnd(level, error)) {
			return false;
		}
		if (!PeriScanConfig.anyZoneEnabled()) {
			error.accept(Component.translatable("periscan.msg.all_disabled"));
			return false;
		}
		if (rejectOtherDimension(level, error, profile)) {
			return false;
		}
		// Profiles are checked on add, but files may have been edited by hand.
		if (rejectTooLarge(error, profile)) {
			return false;
		}
		List<Component> problems = ScanManager.INSTANCE.activate(
				level.dimension(), profile.minChunk(), profile.maxChunk());
		for (Component problem : problems) {
			feedback.accept(problem);
		}
		return true;
	}
}
