package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.persist.PeriProfile;

import java.time.LocalDate;
import java.util.regex.Pattern;

/**
 * A profile kept by the server: the perimeter itself and the day it was last used.
 *
 * @param area     the perimeter, as the client stores it
 * @param lastUsed the day it was last added, downloaded, scanned or changed;
 *                 the profile is removed some days after it (see {@link #expired})
 *                 unless an addon keeps it
 */
public record ServerProfile(PeriProfile area, LocalDate lastUsed) {
	/**
	 * The characters of profile names: those of an unquoted command argument.
	 * Addons such as PeriWatch put the name into commands that run with the
	 * console's permissions, so it may not hold a space or anything else that
	 * could change what the command does.
	 */
	private static final Pattern NAME = Pattern.compile("[0-9A-Za-z_.+-]+");

	/** Whether the text can be a profile name; see {@link #NAME}. */
	public static boolean isValidName(String name) {
		return name != null && NAME.matcher(name).matches();
	}

	public String name() {
		return area.name();
	}

	public ServerProfile withLastUsed(LocalDate lastUsed) {
		return new ServerProfile(area, lastUsed);
	}

	/**
	 * Whether the profile was not used for the given days.
	 *
	 * @param days days unused before a profile expires; 0 or less for never
	 */
	public boolean expired(LocalDate today, int days) {
		return days > 0 && !lastUsed.plusDays(days).isAfter(today);
	}
}
