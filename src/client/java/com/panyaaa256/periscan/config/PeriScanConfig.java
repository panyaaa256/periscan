package com.panyaaa256.periscan.config;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.scan.ScanSettings;
import com.panyaaa256.periscan.zone.Zone;
import dev.isxander.yacl3.config.v2.api.ConfigClassHandler;
import dev.isxander.yacl3.config.v2.api.SerialEntry;
import dev.isxander.yacl3.config.v2.api.serializer.GsonConfigSerializerBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class PeriScanConfig {
	/** Loads and saves the config file. */
	public static ConfigClassHandler<PeriScanConfig> handler() {
		return Holder.HANDLER;
	}

	// Created on first use, so a PeriScanConfig can be made (e.g. in tests)
	// without YACL setting up its serializer.
	private static final class Holder {
		static final ConfigClassHandler<PeriScanConfig> HANDLER = ConfigClassHandler.createBuilder(PeriScanConfig.class)
				.id(PeriScan.id("config"))
				.serializer(config -> GsonConfigSerializerBuilder.create(config)
						.setPath(FabricLoader.getInstance().getConfigDir().resolve(PeriScan.MOD_ID + ".json"))
						.build())
				.build();
	}

	// Ranges the settings screen allows; sanitize() keeps values read from the file inside them too.
	public static final int MIN_TRENCH_WIDTH = 3;
	public static final int MAX_TRENCH_WIDTH = 32;
	public static final int MIN_SCAN_Y = -2032;
	public static final int MAX_SCAN_Y = 2031;
	public static final int MIN_FALLING_RUN = 2;
	public static final int MAX_FALLING_RUN = 64;
	public static final int MIN_LAYERS_PER_PASS = 1;
	public static final int MAX_LAYERS_PER_PASS = 8;
	public static final int MIN_TNT_HEIGHT = 1;
	public static final int MAX_TNT_HEIGHT = 384;

	// YACL is optional (the server side does not need it). Without it the config
	// file can be neither read, saved nor edited: the defaults are used, and
	// changes made from the keys last until the game closes.
	private static final class Fallback {
		static final PeriScanConfig INSTANCE = new PeriScanConfig();
	}

	/** Whether YACL, which reads, saves and edits the config, is installed. */
	public static boolean yaclLoaded() {
		return FabricLoader.getInstance().isModLoaded("yet_another_config_lib_v3");
	}

	public static PeriScanConfig get() {
		return yaclLoaded() ? handler().instance() : Fallback.INSTANCE;
	}

	/**
	 * Reads the config file and fixes values out of range. Returns whether the
	 * file had such values (they are then saved fixed). Does nothing without YACL.
	 */
	public static boolean load() {
		if (!yaclLoaded()) {
			return false;
		}
		handler().load();
		if (!get().sanitize()) {
			return false;
		}
		save();
		return true;
	}

	/** Saves the config file. Does nothing without YACL. */
	public static void save() {
		if (yaclLoaded()) {
			handler().save();
		}
	}

	public static boolean anyZoneEnabled() {
		PeriScanConfig config = get();
		for (Zone zone : Zone.VALUES) {
			if (config.zone(zone).enabled) {
				return true;
			}
		}
		return false;
	}

	/** The settings of the given zone. */
	public ZoneSettings zone(Zone zone) {
		return switch (zone) {
			case TRENCH_OUTER -> trenchOuter;
			case TRENCH_INNER -> trenchInner;
			case BOTTOM_TRENCH -> bottomTrench;
			case EATER -> eater;
		};
	}

	/** The values a scan depends on, copied so later config edits do not change them. */
	public ScanSettings scanSettings() {
		return new ScanSettings(northSouthWidth, eastWestWidth, scanMaxY,
				blockZone(trenchOuter), blockZone(trenchInner), bottomTrench.enabled, blockZone(eater),
				List.copyOf(trenchInner.fenceBlocks), trenchInner.fallingRunLength, eater.includeTrench, eater.minY,
				waterloggedExcludePushDestroy, List.copyOf(waterloggedBlacklist),
				new ScanSettings.ObsidianRisk(obsidianRisk.enabled, obsidianRisk.layersPerPass,
						obsidianRisk.originY, obsidianRisk.tntPrimedHeight));
	}

	private static ScanSettings.BlockZone blockZone(BlockZoneSettings settings) {
		return new ScanSettings.BlockZone(settings.enabled, List.copyOf(settings.blocks), settings.waterlogged);
	}

	// Trench thickness in columns. northSouth runs along the Z axis, eastWest along the X axis.
	@SerialEntry
	public int northSouthWidth = 12;
	@SerialEntry
	public int eastWestWidth = 3;

	// Upper Y bound of the scan (inclusive). The lower bound is fixed per
	// dimension just above the bedrock floor (see ScanManager.scanMinY).
	@SerialEntry
	public int scanMaxY = 128;

	// Highlight chunks inside the region that have not been scanned yet (not
	// loaded since the region was activated) as chunk-sized boxes.
	@SerialEntry
	public boolean showPendingChunks = true;
	@SerialEntry
	public Color pendingChunkColor = new Color(0xFF8800);

	// false hides everything this mod draws (highlights and pending chunk boxes)
	// while the scan keeps running. Also switched by a key (see PeriKeybinds).
	@SerialEntry
	public boolean showHighlights = true;

	/** Where a scan runs. */
	public enum ScanSide {
		// On the server when it has PeriScan: it also reads the chunks that are not
		// loaded from the save. On a server without PeriScan the client scans.
		SERVER,
		// Always on the client: only the chunks the client has loaded are scanned.
		CLIENT
	}

	@SerialEntry
	public ScanSide scanSide = ScanSide.SERVER;

	/** Settings every zone has. */
	public static class ZoneSettings {
		public boolean enabled = true;
		// false hides the zone's highlights; unlike enabled, the zone is still scanned.
		public boolean visible = true;
		public Color color = Color.WHITE;

		ZoneSettings() {
		}

		ZoneSettings(boolean enabled) {
			this.enabled = enabled;
		}
	}

	/** A zone highlighting configured blocks. */
	public static class BlockZoneSettings extends ZoneSettings {
		// Entries are block ids ("minecraft:obsidian") or block tags ("#minecraft:walls").
		public List<String> blocks = new ArrayList<>();
		public boolean waterlogged = false;

		BlockZoneSettings() {
		}

		BlockZoneSettings(List<String> blocks, boolean waterlogged) {
			this.blocks = new ArrayList<>(blocks);
			this.waterlogged = waterlogged;
		}
	}

	public static final class TrenchInnerSettings extends BlockZoneSettings {
		// Blocks whose state can change under the trencher (neighbor-connecting shapes
		// and redstone-reactive blocks) only obstruct it in specific columns (1-based
		// from the perimeter edge, index % 3 == 2); entries here are only highlighted
		// there.
		public List<String> fenceBlocks = new ArrayList<>(List.of(
				"#periscan:connecting",
				"#periscan:redstone_reactive"));
		// Highlight runs of at least this many falling blocks (sand, gravel, ...) along
		// the trencher's direction of travel inside the trench body. Air, liquids and
		// blocks destroyed by a piston push don't count but don't interrupt the run
		// either; only other blocks end it.
		public int fallingRunLength = 10;

		TrenchInnerSettings() {
			// #periscan:immovable covers everything piston-immovable (chests, spawners,
			// sculk blocks, obsidian, reinforced deepslate, ...) in one entry.
			super(List.of("#periscan:immovable"), false);
		}
	}

	public static final class EaterSettings extends BlockZoneSettings {
		// true: the eater zone covers the whole specified region including the trenches;
		// false: only the interior with the trench strips removed.
		public boolean includeTrench = false;
		// Lowest Y (inclusive) the eater zone highlights; the zone skips the layers
		// below it. The default, the lowest Y the screen allows, skips none.
		public int minY = MIN_SCAN_Y;

		EaterSettings() {
			super(List.of(
					"minecraft:obsidian",
					"minecraft:ender_chest",
					"minecraft:vault",
					"minecraft:trial_spawner",
					"minecraft:reinforced_deepslate",
					"minecraft:kelp",
					"minecraft:kelp_plant"), true);
		}
	}

	@SerialEntry
	public BlockZoneSettings trenchOuter = new BlockZoneSettings(List.of(
			"minecraft:sculk_sensor",
			"minecraft:calibrated_sculk_sensor",
			"minecraft:lava"), false);

	@SerialEntry
	public TrenchInnerSettings trenchInner = new TrenchInnerSettings();

	// Bottom two scanned layers of the trench body: everything except air and
	// liquids is highlighted, and the trench inner zone excludes those layers.
	// Off by default: before the trench is dug its whole floor would light up.
	@SerialEntry
	public ZoneSettings bottomTrench = new ZoneSettings(false);

	@SerialEntry
	public EaterSettings eater = new EaterSettings();

	/**
	 * The obsidian prediction: lava sources the world eater will turn to
	 * obsidian, worked out by a server with PeriScan. It is not a zone of its
	 * own: it only adds to a scan of the zones.
	 */
	public static final class ObsidianRiskSettings extends ZoneSettings {
		// Layers the eater digs per pass, and the highest layer of its first pass.
		public int layersPerPass = 2;
		public int originY = 63;
		// Height of the eater's TNT when primed, above the top of the plane it digs.
		public int tntPrimedHeight = 75;

		ObsidianRiskSettings() {
			super(false);
			color = new Color(0xAA00FF);
		}
	}

	@SerialEntry
	public ObsidianRiskSettings obsidianRisk = new ObsidianRiskSettings();

	// Waterlogged-check exclusions, shared by all zones. Only waterlogged blocks are
	// highlighted (plain water sources never are). Blocks destroyed by a piston push
	// (leaves, coral, pointed dripstone, ...) can be excluded automatically.
	@SerialEntry
	public boolean waterloggedExcludePushDestroy = true;
	@SerialEntry
	public List<String> waterloggedBlacklist = new ArrayList<>();

	/**
	 * Brings values edited by hand back into what the settings screen allows:
	 * numbers are clamped to its ranges, missing values get their defaults and
	 * empty entries are dropped from the block lists. Returns whether anything
	 * changed.
	 */
	public boolean sanitize() {
		PeriScanConfig defaults = new PeriScanConfig();
		Sanitizer fix = new Sanitizer();
		northSouthWidth = fix.clamp(northSouthWidth, MIN_TRENCH_WIDTH, MAX_TRENCH_WIDTH);
		eastWestWidth = fix.clamp(eastWestWidth, MIN_TRENCH_WIDTH, MAX_TRENCH_WIDTH);
		scanMaxY = fix.clamp(scanMaxY, MIN_SCAN_Y, MAX_SCAN_Y);
		pendingChunkColor = fix.orDefault(pendingChunkColor, defaults.pendingChunkColor);
		// Gson reads a name that is not one of the values as null.
		scanSide = fix.orDefault(scanSide, defaults.scanSide);
		waterloggedBlacklist = fix.entries(waterloggedBlacklist, defaults.waterloggedBlacklist);

		trenchOuter = fix.orDefault(trenchOuter, defaults.trenchOuter);
		trenchInner = fix.orDefault(trenchInner, defaults.trenchInner);
		bottomTrench = fix.orDefault(bottomTrench, defaults.bottomTrench);
		eater = fix.orDefault(eater, defaults.eater);
		obsidianRisk = fix.orDefault(obsidianRisk, defaults.obsidianRisk);
		fix.zone(trenchOuter, defaults.trenchOuter);
		fix.zone(trenchInner, defaults.trenchInner);
		fix.zone(bottomTrench, defaults.bottomTrench);
		fix.zone(eater, defaults.eater);
		fix.zone(obsidianRisk, defaults.obsidianRisk);
		obsidianRisk.layersPerPass = fix.clamp(obsidianRisk.layersPerPass, MIN_LAYERS_PER_PASS, MAX_LAYERS_PER_PASS);
		obsidianRisk.originY = fix.clamp(obsidianRisk.originY, MIN_SCAN_Y, MAX_SCAN_Y);
		obsidianRisk.tntPrimedHeight = fix.clamp(obsidianRisk.tntPrimedHeight, MIN_TNT_HEIGHT, MAX_TNT_HEIGHT);
		eater.minY = fix.clamp(eater.minY, MIN_SCAN_Y, MAX_SCAN_Y);
		trenchInner.fenceBlocks = fix.entries(trenchInner.fenceBlocks, defaults.trenchInner.fenceBlocks);
		trenchInner.fallingRunLength = fix.clamp(trenchInner.fallingRunLength, MIN_FALLING_RUN, MAX_FALLING_RUN);
		return fix.changed;
	}

	/** Fixes single values for {@link #sanitize()}, remembering whether any changed. */
	private static final class Sanitizer {
		boolean changed;

		int clamp(int value, int min, int max) {
			int clamped = Math.max(min, Math.min(max, value));
			changed |= clamped != value;
			return clamped;
		}

		<T> T orDefault(T value, T defaultValue) {
			if (value == null) {
				changed = true;
				return defaultValue;
			}
			return value;
		}

		/** A missing list becomes the default; null entries are dropped. */
		List<String> entries(List<String> value, List<String> defaultValue) {
			if (value == null) {
				changed = true;
				return new ArrayList<>(defaultValue);
			}
			if (value.contains(null)) {
				changed = true;
				List<String> kept = new ArrayList<>(value);
				kept.removeIf(Objects::isNull);
				return kept;
			}
			return value;
		}

		void zone(ZoneSettings zone, ZoneSettings defaults) {
			zone.color = orDefault(zone.color, defaults.color);
			if (zone instanceof BlockZoneSettings blockZone) {
				blockZone.blocks = entries(blockZone.blocks, ((BlockZoneSettings) defaults).blocks);
			}
		}
	}
}
