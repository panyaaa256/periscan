package com.panyaaa256.periscan.config;

import com.panyaaa256.periscan.scan.ScanSettings;
import com.panyaaa256.periscan.zone.Zone;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PeriScanConfigTest {
	@Test
	void defaultsNeedNoChanges() {
		assertFalse(new PeriScanConfig().sanitize());
	}

	@Test
	void numbersAreClampedToTheScreenRanges() {
		PeriScanConfig config = new PeriScanConfig();
		config.northSouthWidth = 0;
		config.eastWestWidth = 1000;
		config.scanMaxY = Integer.MIN_VALUE;
		config.trenchInner.fallingRunLength = -5;
		config.scanMinY = Integer.MAX_VALUE;

		assertTrue(config.sanitize());
		assertEquals(PeriScanConfig.MIN_TRENCH_WIDTH, config.northSouthWidth);
		assertEquals(PeriScanConfig.MAX_TRENCH_WIDTH, config.eastWestWidth);
		assertEquals(PeriScanConfig.MIN_SCAN_Y, config.scanMaxY);
		assertEquals(PeriScanConfig.MIN_FALLING_RUN, config.trenchInner.fallingRunLength);
		assertEquals(PeriScanConfig.MAX_SCAN_Y, config.scanMinY);
	}

	@Test
	void missingValuesGetTheirDefaults() {
		PeriScanConfig defaults = new PeriScanConfig();
		PeriScanConfig config = new PeriScanConfig();
		config.pendingChunkColor = null;
		config.eater = null;
		config.trenchOuter.color = null;
		config.trenchOuter.blocks = null;

		assertTrue(config.sanitize());
		assertEquals(defaults.pendingChunkColor, config.pendingChunkColor);
		assertEquals(defaults.eater.blocks, config.eater.blocks);
		assertEquals(defaults.trenchOuter.color, config.trenchOuter.color);
		assertEquals(defaults.trenchOuter.blocks, config.trenchOuter.blocks);
	}

	@Test
	void scanSettingsCopyTheScanValues() {
		PeriScanConfig config = new PeriScanConfig();
		config.northSouthWidth = 5;
		config.bottomTrench.enabled = true;
		config.eater.includeTrench = true;
		config.trenchInner.fallingRunLength = 7;
		config.scanMinY = 30;

		ScanSettings settings = config.scanSettings();
		assertEquals(5, settings.trenches().northSouthWidth());
		assertTrue(settings.trenches().bottom());
		assertTrue(settings.trenches().inEaterArea());
		assertEquals(7, settings.trenches().fallingRunLength());
		assertEquals(30, settings.scanMinY());
		assertEquals(config.eater.blocks, settings.eater().blocks());
		assertEquals(config.trenchInner.fenceBlocks, settings.trenches().fenceBlocks());

		// Later config edits do not reach settings already taken.
		config.eater.blocks.add("minecraft:stone");
		assertFalse(settings.eater().blocks().contains("minecraft:stone"));
	}

	@Test
	void colorsAndWhatIsShownAreNotScanSettings() {
		// Saving only these in the settings screen keeps the scan (see ScanManager.rescan).
		PeriScanConfig config = new PeriScanConfig();
		ScanSettings settings = config.scanSettings();
		config.showHighlights = false;
		config.loadedChunksOnly = true;
		config.showPendingChunks = false;
		config.pendingChunkColor = Color.RED;
		for (Zone zone : Zone.VALUES) {
			config.zone(zone).visible = false;
			config.zone(zone).color = Color.RED;
		}
		// Not a zone, but shown and colored like one.
		config.obsidianRisk.visible = false;
		config.obsidianRisk.color = Color.RED;
		assertEquals(settings, config.scanSettings());

		config.obsidianRisk.enabled = true;
		assertNotEquals(settings, config.scanSettings());
	}

	@Test
	void nullEntriesAreDroppedFromBlockLists() {
		PeriScanConfig config = new PeriScanConfig();
		config.waterloggedBlacklist = new ArrayList<>(Arrays.asList("minecraft:oak_stairs", null));

		assertTrue(config.sanitize());
		assertEquals(List.of("minecraft:oak_stairs"), config.waterloggedBlacklist);
	}
}
