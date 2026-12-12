package com.panyaaa256.periscan.server.profile;

import com.panyaaa256.periscan.api.PeriScanServer;
import com.panyaaa256.periscan.persist.PeriProfile;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

// No server runs here, so nothing is saved; the store still holds the changes.
class ServerProfileStoreTest {
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 12);

	private static ServerProfile profile(String name, int minX, LocalDate lastUsed) {
		return new ServerProfile(new PeriProfile(name, minX, 0, minX + 1, 1, "minecraft:overworld", "2026-12-01"),
				lastUsed);
	}

	@Test
	void listenersHearOfChangedAreasButNotOfUse() {
		List<String> events = new ArrayList<>();
		ServerProfileStore.addListener(new PeriScanServer.ProfileListener() {
			@Override
			public void profileAdded(PeriProfile profile) {
				events.add("added " + profile.name() + " " + profile.minX());
			}

			@Override
			public void profileRemoved(PeriProfile profile) {
				events.add("removed " + profile.name() + " " + profile.minX());
			}
		});
		ServerProfileStore.put(profile("listened", 0, TODAY));
		ServerProfileStore.touch("listened");
		ServerProfileStore.put(profile("listened", 0, TODAY.minusDays(1)));
		ServerProfileStore.put(profile("listened", 5, TODAY));
		ServerProfileStore.remove("listened");
		ServerProfileStore.remove("listened");
		assertEquals(List.of("added listened 0", "removed listened 0", "added listened 5", "removed listened 5"),
				events);
	}

	@Test
	void keptProfilesDoNotExpire() {
		ServerProfileStore.keep(name -> name.equals("kept"));
		ServerProfileStore.put(profile("kept", 0, TODAY.minusDays(100)));
		ServerProfileStore.put(profile("left", 0, TODAY.minusDays(100)));
		ServerProfileStore.put(profile("recent", 0, TODAY));
		ServerProfileStore.removeExpired(TODAY);
		assertNotNull(ServerProfileStore.get("kept"));
		assertNull(ServerProfileStore.get("left"));
		assertNotNull(ServerProfileStore.get("recent"));
	}
}
