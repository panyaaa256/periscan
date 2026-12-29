package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.compat.VersionCompat;
import com.panyaaa256.periscan.network.TranslatableMessage;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.Locale;
import java.util.OptionalInt;

/** What the player is told about the active scan as it goes on. Nothing is shown while there is no player. */
final class ScanNotices {
	private ScanNotices() {
	}

	/** The zones were all disabled, so the scan ended. */
	static void allZonesDisabled() {
		chat(Component.translatable("periscan.msg.all_disabled"));
	}

	/** Shown above the hotbar: how many chunks are left to scan. */
	static void pendingChunks(String key, int chunks) {
		overlay(Component.translatable(key, chunks));
	}

	/** The server has scanned every chunk it could; the numbers are those of the chunks it could not. */
	static void finished(double seconds, int ungenerated, int unreadable) {
		chat(Component.translatable("periscan.msg.remote_scan_finished", String.format(Locale.ROOT, "%.1f", seconds)));
		// Red, like the errors of the /peri command: part of the region was not scanned.
		if (ungenerated > 0) {
			chat(Component.translatable("periscan.msg.ungenerated_chunks", ungenerated).withStyle(ChatFormatting.RED));
		}
		if (unreadable > 0) {
			chat(Component.translatable("periscan.msg.unreadable_chunks", unreadable).withStyle(ChatFormatting.RED));
		}
	}

	/** The server does not work the obsidian prediction out. Not an error: it is the server's to offer. */
	static void obsidianRiskOff() {
		chat(Component.translatable("periscan.msg.obsidian_risk_off").withStyle(ChatFormatting.YELLOW));
	}

	/** The server scans without the obsidian prediction, as its config is wrong. */
	static void obsidianRiskConfigWarning(TranslatableMessage reason) {
		// Yellow, like obsidianRiskOff: the scan itself goes on.
		chat(Component.translatable("periscan.msg.obsidian_risk_config_warning", text(reason))
				.withStyle(ChatFormatting.YELLOW));
	}

	/** The server did not start the scan, as its config is wrong. */
	static void refused(TranslatableMessage reason) {
		chat(Component.translatable("periscan.msg.obsidian_risk_config_error", text(reason))
				.withStyle(ChatFormatting.RED));
	}

	/**
	 * Shown above the hotbar, like the chunks left to scan: the server is
	 * working out an area of the obsidian prediction, on the pass of the given
	 * Y if it is on one.
	 */
	static void obsidianRiskProgress(OptionalInt passY) {
		overlay(passY.isPresent()
				? Component.translatable("periscan.msg.obsidian_risk_predicting_y", passY.getAsInt())
				: Component.translatable("periscan.msg.obsidian_risk_predicting"));
	}

	private static MutableComponent text(TranslatableMessage message) {
		return Component.translatable(message.key(), message.args().toArray());
	}

	private static void chat(Component message) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) {
			VersionCompat.sendChat(player, message);
		}
	}

	private static void overlay(Component message) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) {
			VersionCompat.sendOverlay(player, message);
		}
	}
}
