package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.scan.ScanSettings.BlockZone;
import com.panyaaa256.periscan.scan.ScanSettings.Trenches;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanSettingsTest {
	private static final BlockZone OUTER = new BlockZone(true, List.of("minecraft:lava"), false);
	private static final BlockZone INNER = new BlockZone(true, List.of("#periscan:immovable"), false);
	private static final Trenches TRENCHES = new Trenches(12, 3, OUTER, INNER, false, List.of("#minecraft:walls"), 10);
	private static final BlockZone EATER = new BlockZone(true, List.of("#periscan:unblastable"), true);
	private static final ScanSettings SETTINGS = new ScanSettings(TRENCHES, 319, -59, EATER, true);

	// The codecs of ScanSettings load Minecraft's classes.
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void theEaterZoneAndThePredictionLeaveTheTrenchesAlike() {
		assertTrue(SETTINGS.scansTrenchesLike(SETTINGS));
		assertTrue(SETTINGS.scansTrenchesLike(SETTINGS.withEater(new BlockZone(false, List.of("minecraft:dirt"), false))));
		assertTrue(SETTINGS.scansTrenchesLike(new ScanSettings(TRENCHES, 319, -59, EATER, false)));
	}

	@Test
	void theTrenchesAndTheScannedHeightDoNot() {
		assertFalse(SETTINGS.scansTrenchesLike(trenches(new Trenches(11, 3, OUTER, INNER, false, List.of("#minecraft:walls"), 10))));
		assertFalse(SETTINGS.scansTrenchesLike(trenches(new Trenches(12, 3,
				new BlockZone(false, List.of("minecraft:lava"), false), INNER, false, List.of("#minecraft:walls"), 10))));
		assertFalse(SETTINGS.scansTrenchesLike(trenches(new Trenches(12, 3, OUTER,
				new BlockZone(true, List.of("#periscan:immovable"), true), false, List.of("#minecraft:walls"), 10))));
		assertFalse(SETTINGS.scansTrenchesLike(trenches(new Trenches(12, 3, OUTER, INNER, true, List.of("#minecraft:walls"), 10))));
		assertFalse(SETTINGS.scansTrenchesLike(trenches(new Trenches(12, 3, OUTER, INNER, false, List.of(), 10))));
		assertFalse(SETTINGS.scansTrenchesLike(trenches(new Trenches(12, 3, OUTER, INNER, false, List.of("#minecraft:walls"), 9))));
		assertFalse(SETTINGS.scansTrenchesLike(new ScanSettings(TRENCHES, 318, -59, EATER, true)));
		assertFalse(SETTINGS.scansTrenchesLike(new ScanSettings(TRENCHES, 319, -58, EATER, true)));
	}

	private static ScanSettings trenches(Trenches trenches) {
		return new ScanSettings(trenches, 319, -59, EATER, true);
	}
}
