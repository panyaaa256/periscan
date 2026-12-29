package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.network.ObsidianRiskErrorPayload;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.server.config.ObsidianPredictionConfig;
import com.panyaaa256.periscan.server.config.SharedScanConfig;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/** What the server tells the players about their scans, besides the results: where they come from, and what is set wrong. */
final class ScanMessages {
	private ScanMessages() {
	}

	/**
	 * Tells the player when the scan asks for the obsidian prediction and the
	 * server config has it set wrong: the prediction would be for some other
	 * eater's TNT, so the scan goes on without it. A client that does not know
	 * the payload tells the player that the server does not work the
	 * prediction out (see ScanFinishedPayload).
	 */
	static void warnOfInvalidPrediction(ServerPlayer player, ScanStartPayload request, ObsidianPredictionConfig risk) {
		if (ServerScanSession.asksForObsidianPrediction(request) && risk instanceof ObsidianPredictionConfig.Invalid invalid) {
			if (ServerPlayNetworking.canSend(player, ObsidianRiskErrorPayload.TYPE)) {
				ServerPlayNetworking.send(player, new ObsidianRiskErrorPayload(request.scanId(), invalid.reason()));
			}
			PeriScan.LOGGER.debug("PeriScan: {}'s scan asks for the obsidian prediction, which is set wrong, so it goes on without it: {}",
					player.getName().getString(), invalid.error());
		}
	}

	/** Tells the player that the eater zone of their scan comes from the shared scan, and of its config's problems. */
	static void tellShared(ServerPlayer player, SharedScan shared) {
		player.sendSystemMessage(sharedMessage(shared.name()));
		for (Component warning : shared.warnings()) {
			player.sendSystemMessage(warning);
		}
	}

	/** Reports the server's list's unusable entries and unknown tags, in the log and for the players. */
	static List<Component> configWarnings(ZoneScanner scanner, List<String> invalidEntries) {
		List<Component> warnings = new ArrayList<>();
		for (String entry : invalidEntries) {
			PeriScan.LOGGER.warn("PeriScan: {}: \"{}\" is neither a block nor a tag; ignored", SharedScanConfig.KEY, entry);
			warnings.add(Component.translatableWithFallback("periscan.msg.shared_invalid_entry",
					"PeriScan: the server's shared scan ignores \"%s\", which is neither a block nor a tag.", entry));
		}
		for (String entry : scanner.unknownTags()) {
			PeriScan.LOGGER.warn("PeriScan: {}: the world has no block tag {}; it matches nothing",
					SharedScanConfig.KEY, entry);
			warnings.add(Component.translatableWithFallback("periscan.msg.shared_unknown_tag",
					"PeriScan: this world has no tag %s, so it matches nothing in the server's shared scan. Check the spelling.",
					entry));
		}
		return List.copyOf(warnings);
	}

	/**
	 * The chat message telling a player that the eater zone of their scan
	 * comes from the server's shared scan. A client without the key (PeriScan
	 * 2.6.0) shows the English text.
	 */
	private static Component sharedMessage(String profile) {
		return Component.translatableWithFallback("periscan.msg.shared_scan",
				"PeriScan: the server keeps this area scanned for everyone (server profile %s). "
						+ "\"Eater area\" highlights the blocks of the server's list, not those of your settings.", profile);
	}

	/** The chat message telling a player that the shared scan they look at was changed or ended. */
	static Component retiredMessage(String profile) {
		return Component.translatableWithFallback("periscan.msg.shared_scan_changed",
				"PeriScan: the server changed or stopped its scan of this area for everyone (server profile %s). "
						+ "Run /peri scan reload to scan it as it is now.", profile);
	}
}
