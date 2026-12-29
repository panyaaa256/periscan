package com.panyaaa256.periscan.persist;

import java.util.regex.Pattern;

/** What the name of a profile kept by the server may be. */
public final class ProfileNames {
	/**
	 * The characters of profile names: those of an unquoted command argument.
	 * Addons such as PeriWatch put the name into commands that run with the
	 * console's permissions, so it may not hold a space or anything else that
	 * could change what the command does.
	 */
	private static final Pattern NAME = Pattern.compile("[0-9A-Za-z_.+-]+");

	private ProfileNames() {
	}

	/** Whether the text can be a profile name; see {@link #NAME}. */
	public static boolean isValid(String name) {
		return name != null && NAME.matcher(name).matches();
	}
}
