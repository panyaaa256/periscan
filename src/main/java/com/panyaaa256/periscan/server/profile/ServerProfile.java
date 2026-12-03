package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.persist.PeriProfile;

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
 */
public record ServerProfile(PeriProfile area, boolean watch, String schematic) {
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
		return new ServerProfile(area, watch, schematic);
	}

	public ServerProfile withSchematic(String schematic) {
		return new ServerProfile(area, watch, schematic);
	}
}
