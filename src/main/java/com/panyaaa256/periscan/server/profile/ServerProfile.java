package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.persist.PeriProfile;

import java.time.LocalDate;

/**
 * A profile kept by the server: the perimeter itself and the day it was last used.
 *
 * @param area     the perimeter, as the client stores it
 * @param lastUsed the day it was last added, downloaded, scanned or changed;
 *                 the profile is removed some days after it (see {@link #expired})
 *                 unless an addon keeps it
 */
public record ServerProfile(PeriProfile area, LocalDate lastUsed) {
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
