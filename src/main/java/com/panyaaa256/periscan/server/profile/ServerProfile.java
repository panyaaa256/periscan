package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.persist.PeriProfile;

import java.time.LocalDate;
import java.util.regex.Pattern;

/**
 * A profile kept by the server: the perimeter itself, whether the server
 * watches it (TNT and obsidian; see the hook tasks), and the Syncmatica
 * placement the tasks verify for it.
 *
 * @param area      the perimeter, as the client stores it
 * @param watch     whether the server watches this profile. Off for new
 *                  profiles, as watching runs the configured commands.
 * @param schematic the name (or UUID) of the Syncmatica placement the tasks
 *                  refer to as {schematic}, or null when none is set
 * @param lastUsed  the day it was last added, downloaded, scanned or changed;
 *                  unwatched profiles without a schematic are removed some
 *                  days after it (see {@link #expired})
 */
public record ServerProfile(PeriProfile area, boolean watch, String schematic, LocalDate lastUsed) {
	/**
	 * The characters of profile and schematic names: those of an unquoted
	 * command argument. Both can end up in the commands of the server config,
	 * which run with the console's permissions, so neither may hold a space or
	 * anything else that could change what the command does.
	 */
	private static final Pattern NAME = Pattern.compile("[0-9A-Za-z_.+-]+");

	/** Whether the text can be a profile or schematic name; see {@link #NAME}. */
	public static boolean isValidName(String name) {
		return name != null && NAME.matcher(name).matches();
	}

	public String name() {
		return area.name();
	}

	public ServerProfile withWatch(boolean watch) {
		return new ServerProfile(area, watch, schematic, lastUsed);
	}

	public ServerProfile withSchematic(String schematic) {
		return new ServerProfile(area, watch, schematic, lastUsed);
	}

	public ServerProfile withLastUsed(LocalDate lastUsed) {
		return new ServerProfile(area, watch, schematic, lastUsed);
	}

	/**
	 * Whether the profile is left over: not used for the given days, and
	 * neither watched nor given a schematic (those were set up by an admin).
	 *
	 * @param days days unused before a profile expires; 0 or less for never
	 */
	public boolean expired(LocalDate today, int days) {
		return days > 0 && !watch && schematic == null && !lastUsed.plusDays(days).isAfter(today);
	}
}
