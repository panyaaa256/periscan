package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.ChunkResultsPayload;
import com.panyaaa256.periscan.obsidian.FluidClasses;
import com.panyaaa256.periscan.obsidian.ObsidianRiskSolver;
import com.panyaaa256.periscan.obsidian.TntBlast;
import com.panyaaa256.periscan.scan.FallingRunTracker;
import com.panyaaa256.periscan.scan.ObsidianRiskTracker;
import com.panyaaa256.periscan.scan.ScanSettings;
import com.panyaaa256.periscan.scan.ScanSettings.BlockZone;
import com.panyaaa256.periscan.scan.ZoneDefaults;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.SharedConstants;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.Strategy;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.LongSupplier;

/**
 * Times the server's scan work on generated terrain: run with PERISCAN_BENCH=1
 * (./gradlew :26.3:test --tests '*ScanBenchmark'), and read the lines it
 * prints in the test report's standard output. The checksums tell whether two
 * versions of the code find the same blocks.
 *
 * <p>The region is 8x8 chunks: its edge chunks hold the trenches, the 6x6
 * inside only the eater zone. Half of the chunks are ocean, half land, with
 * the layers of the Overworld (Y -64 to 319).
 */
@EnabledIfEnvironmentVariable(named = "PERISCAN_BENCH", matches = "1")
class ScanBenchmark {
	private static final int SIDE = 8;
	private static final int MIN_SECTION_Y = -4;
	private static final int SECTIONS = 24;
	private static final int FLOOR_Y = -59;
	private static final int MAX_Y = 319;
	private static final int WARMUP = 5;
	private static final int ROUNDS = 21;

	private static LevelChunkSection[][] chunks;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		blockLists();
		chunks = new LevelChunkSection[SIDE * SIDE][];
		for (int chunkX = 0; chunkX < SIDE; chunkX++) {
			for (int chunkZ = 0; chunkZ < SIDE; chunkZ++) {
				chunks[chunkX * SIDE + chunkZ] = generate(chunkX, chunkZ);
			}
		}
	}

	private static ScanSettings playerSettings(boolean eater) {
		return new ScanSettings(
				new ScanSettings.Trenches(12, 3,
						new BlockZone(true, List.of("minecraft:sculk_sensor", "minecraft:calibrated_sculk_sensor",
								"minecraft:lava"), false),
						new BlockZone(true, List.of("#periscan:immovable"), false),
						false, List.of("#periscan:connecting", "#periscan:redstone_reactive"), 10),
				MAX_Y, FLOOR_Y,
				new BlockZone(eater, ZoneDefaults.EATER_BLOCKS, ZoneDefaults.EATER_WATERLOGGED),
				false);
	}

	private static ZoneScanner scanner(ScanSettings settings) {
		List<String> invalid = new ArrayList<>();
		ZoneScanner scanner = new ZoneScanner(Level.OVERWORLD, new ChunkPos(0, 0), new ChunkPos(SIDE - 1, SIDE - 1),
				settings, invalid);
		if (!invalid.isEmpty()) {
			throw new IllegalStateException("invalid entries " + invalid);
		}
		return scanner;
	}

	@Test
	void scanChunks() {
		scan("player scan, every zone", scanner(playerSettings(true)));
		scan("player scan, trenches only (shared eater)", scanner(playerSettings(false)));
		scan("shared scan, eater zone at every layer", scanner(SharedScanConfig.DEFAULT.scanSettings()));
	}

	private static void scan(String name, ZoneScanner scanner) {
		long[] sum = new long[2];
		time(name, () -> {
			sum[0] = 0;
			sum[1] = 0;
			for (int chunkX = 0; chunkX < SIDE; chunkX++) {
				for (int chunkZ = 0; chunkZ < SIDE; chunkZ++) {
					scanner.scanChunk(chunkX, chunkZ, chunks[chunkX * SIDE + chunkZ], MIN_SECTION_Y, FLOOR_Y, MAX_Y,
							(zone, pos) -> {
								sum[0]++;
								sum[1] = sum[1] * 31 + pos * (zone.ordinal() + 7);
							});
				}
			}
			return sum[1];
		}, () -> "found " + sum[0]);
	}

	/**
	 * The bytes of the chunk results a player gets for the region, as
	 * ChunkResultsPayloads of up to 4096 chunks (a tick's worth), against one
	 * payload a chunk with 8 bytes a highlight, as before protocol version 3.
	 * Counts the payload and its identifier, not the frame around it.
	 */
	@Test
	void resultBytes() {
		for (boolean eater : new boolean[] {true, false}) {
			ZoneScanner scanner = scanner(playerSettings(eater));
			long before = 0;
			long after = 0;
			long highlights = 0;
			LongArrayList empty = new LongArrayList();
			List<ChunkResultsPayload.ChunkHighlights> results = new ArrayList<>();
			// The region 8 times over: the chunks of a 64 x 64 region.
			for (int copy = 0; copy < 64; copy++) {
				for (int chunkX = 0; chunkX < SIDE; chunkX++) {
					for (int chunkZ = 0; chunkZ < SIDE; chunkZ++) {
						LongArrayList[] found = new LongArrayList[Zone.VALUES.length];
						for (int zone = 0; zone < found.length; zone++) {
							found[zone] = new LongArrayList();
						}
						scanner.scanChunk(chunkX, chunkZ, chunks[chunkX * SIDE + chunkZ], MIN_SECTION_Y, FLOOR_Y, MAX_Y,
								(zone, pos) -> found[zone.ordinal()].add(pos));
						// The packet id, "periscan:chunk_result", the scan id and the chunk's coordinates.
						before += 1 + 22 + 1 + 8;
						long[][] positions = new long[found.length][];
						int count = 0;
						for (int zone = 0; zone < found.length; zone++) {
							positions[zone] = found[zone].toLongArray();
							before += varIntSize(positions[zone].length) + 8L * positions[zone].length;
							count += positions[zone].length;
						}
						highlights += count;
						// Each copy of the region its own place: 8 regions side by side along X.
						int x = chunkX + copy % 8 * SIDE;
						int z = chunkZ + copy / 8 * SIDE;
						if (count == 0) {
							empty.add(ChunkPosCompat.chunkKey(x, z));
						} else {
							results.add(new ChunkResultsPayload.ChunkHighlights(chunkX, chunkZ, positions));
						}
						if (empty.size() + results.size() == 4096) {
							after += encodedSize(new ChunkResultsPayload(1, empty.toLongArray(), List.copyOf(results)));
							empty.clear();
							results.clear();
						}
					}
				}
			}
			if (!empty.isEmpty() || !results.isEmpty()) {
				after += encodedSize(new ChunkResultsPayload(1, empty.toLongArray(), List.copyOf(results)));
			}
			System.out.printf(Locale.ROOT, "BENCH result bytes, %s: %d before, %d after (%d highlights, %d chunks)%n",
					eater ? "every zone" : "trenches only", before, after, highlights, 64 * SIDE * SIDE);
		}
	}

	private static int varIntSize(int value) {
		int size = 1;
		while ((value & -128) != 0) {
			value >>>= 7;
			size++;
		}
		return size;
	}

	/** The bytes of the payload with its identifier ("periscan:chunk_results") and the packet id. */
	private static long encodedSize(ChunkResultsPayload payload) {
		FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
		ChunkResultsPayload.CODEC.encode(buf, payload);
		return 1 + 23 + buf.readableBytes();
	}

	@Test
	void storeRunBlocks() {
		ZoneScanner scanner = scanner(playerSettings(true));
		long[] used = new long[1];
		time("run blocks of the trench chunks", () -> {
			runBlocks(scanner);
			return 0;
		}, () -> String.format(Locale.ROOT, "blocks %016x", checksum(runBlocks(scanner))));
		// Retained memory of the cache of every trench chunk.
		used[0] = retained(() -> runBlocks(scanner));
		System.out.printf(Locale.ROOT, "BENCH run block cache: about %d bytes per trench chunk%n",
				used[0] / (4 * SIDE - 4));
	}

	/** A checksum of the kept run blocks of the region. */
	private static long checksum(RunBlockCache cache) {
		long sum = 0;
		for (int x = 0; x < SIDE * 16; x++) {
			for (int z = 0; z < SIDE * 16; z++) {
				for (int y = FLOOR_Y; y <= MAX_Y; y++) {
					FallingRunTracker.RunBlock block = cache.at(x, y, z);
					if (block != null) {
						sum = sum * 31 + block.ordinal() + 1;
					}
				}
			}
		}
		return sum;
	}

	/** The run blocks of the trench chunks, stored as the server does. */
	private static RunBlockCache runBlocks(ZoneScanner scanner) {
		List<ZoneLayout.TrenchStrip> strips = scanner.layout().trenchStrips();
		RunBlockCache cache = new RunBlockCache(FLOOR_Y, MAX_Y, strips.stream().map(ZoneLayout.TrenchStrip::rect).toList());
		for (int chunkX = 0; chunkX < SIDE; chunkX++) {
			for (int chunkZ = 0; chunkZ < SIDE; chunkZ++) {
				int originX = chunkX << 4;
				int originZ = chunkZ << 4;
				if (strips.stream().anyMatch(strip -> strip.rect().intersectsChunk(originX, originZ))) {
					cache.storeChunk(chunkX, chunkZ, chunks[chunkX * SIDE + chunkZ], MIN_SECTION_Y);
				}
			}
		}
		return cache;
	}

	@Test
	void fallingRuns() {
		ZoneScanner scanner = scanner(playerSettings(true));
		RunBlockCache cache = runBlocks(scanner);
		long[] found = new long[1];
		time("falling runs: mark the trench chunks, then flush", () -> {
			FallingRunTracker runs = new FallingRunTracker();
			for (int chunkX = 0; chunkX < SIDE; chunkX++) {
				for (int chunkZ = 0; chunkZ < SIDE; chunkZ++) {
					if (chunkX == 0 || chunkZ == 0 || chunkX == SIDE - 1 || chunkZ == SIDE - 1) {
						markFallingRuns(scanner, runs, chunkX, chunkZ, cache);
					}
				}
			}
			runs.flush(cache, scanner.layout().region(), scanner.fallingRunLength());
			found[0] = runs.alongX().size() + runs.alongZ().size();
			long sum = 0;
			for (long pos : runs.alongX()) {
				sum += pos * 3;
			}
			for (long pos : runs.alongZ()) {
				sum += pos * 7;
			}
			return sum;
		}, () -> "highlighted " + found[0]);
	}

	/** The server's marking of a scanned trench chunk's falling-run lines. */
	private static void markFallingRuns(ZoneScanner scanner, FallingRunTracker runs, int chunkX, int chunkZ,
			RunBlockCache cache) {
		scanner.markFallingRuns(runs, chunkX, chunkZ, FLOOR_Y, MAX_Y, cache, true);
	}

	@Test
	void extractFluidClasses() {
		FluidClasses classes = tagFreeClasses();
		ObsidianRiskSolver.Settings settings = ObsidianRiskSolver.Settings.of(2, 63, FLOOR_Y, classes);
		ObsidianRiskTracker tracker = new ObsidianRiskTracker(0, 0, SIDE * 16 - 1, SIDE * 16 - 1, classes, settings,
				-64, MAX_Y);
		time("obsidian prediction: classes of every chunk", () -> {
			long sum = 0;
			for (LevelChunkSection[] sections : chunks) {
				sum = sum * 31 + Arrays.hashCode(tracker.extract(sections, MIN_SECTION_Y));
			}
			return sum;
		}, () -> "");
	}

	/**
	 * Classes that tell open space without the block tags vanilla's test uses,
	 * as they are not bound in tests (see FluidClassesTest).
	 */
	private static FluidClasses tagFreeClasses() {
		return new FluidClasses(TntBlast.explosionHeight(75),
				state -> state.isAir() || state.is(Blocks.SEAGRASS) || state.is(Blocks.SHORT_GRASS));
	}

	/** Times the work over ROUNDS rounds after WARMUP, and prints the median per chunk. */
	private static void time(String name, LongSupplier work, java.util.function.Supplier<String> note) {
		long checksum = 0;
		for (int i = 0; i < WARMUP; i++) {
			checksum = work.getAsLong();
		}
		long[] nanos = new long[ROUNDS];
		for (int i = 0; i < ROUNDS; i++) {
			long start = System.nanoTime();
			long sum = work.getAsLong();
			nanos[i] = System.nanoTime() - start;
			if (sum != checksum) {
				throw new IllegalStateException(name + ": the result changed between rounds");
			}
		}
		Arrays.sort(nanos);
		System.out.printf(Locale.ROOT, "BENCH %s: %.1f us per chunk, checksum %016x %s%n", name,
				nanos[ROUNDS / 2] / 1000.0 / (SIDE * SIDE), checksum, note.get());
	}

	/** The heap the object made by the supplier holds, roughly. */
	private static long retained(java.util.function.Supplier<Object> make) {
		gc();
		long before = usedHeap();
		Object kept = make.get();
		gc();
		long after = usedHeap();
		if (kept.hashCode() == 42) {
			System.out.print("");
		}
		return after - before;
	}

	private static void gc() {
		for (int i = 0; i < 3; i++) {
			System.gc();
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}

	private static long usedHeap() {
		Runtime runtime = Runtime.getRuntime();
		return runtime.totalMemory() - runtime.freeMemory();
	}

	// Terrain: deepslate and stone with ores, caves, gravel and the lava of deep
	// caves; above, an ocean with kelp and seagrass, or land with trees.

	// Made once the game is bootstrapped.
	private static BlockState[] DEEP_ORES;
	private static BlockState[] ORES;
	private static BlockState[] STONES;

	private static void blockLists() {
		DEEP_ORES = new BlockState[] {
				Blocks.DEEPSLATE_IRON_ORE.defaultBlockState(), Blocks.DEEPSLATE_COPPER_ORE.defaultBlockState(),
				Blocks.DEEPSLATE_GOLD_ORE.defaultBlockState(), Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState(),
				Blocks.DEEPSLATE_DIAMOND_ORE.defaultBlockState(), Blocks.DEEPSLATE_LAPIS_ORE.defaultBlockState()};
		ORES = new BlockState[] {
				Blocks.COAL_ORE.defaultBlockState(), Blocks.IRON_ORE.defaultBlockState(),
				Blocks.COPPER_ORE.defaultBlockState(), Blocks.GOLD_ORE.defaultBlockState()};
		STONES = new BlockState[] {
				Blocks.GRANITE.defaultBlockState(), Blocks.DIORITE.defaultBlockState(),
				Blocks.ANDESITE.defaultBlockState()};
	}

	private static LevelChunkSection[] generate(int chunkX, int chunkZ) {
		Random random = new Random(chunkX * 341873128712L + chunkZ * 132897987541L);
		boolean ocean = ((chunkX + chunkZ) & 1) == 0;
		LevelChunkSection[] sections = new LevelChunkSection[SECTIONS];
		for (int i = 0; i < SECTIONS; i++) {
			sections[i] = new LevelChunkSection(new PalettedContainer<>(Blocks.AIR.defaultBlockState(),
					Strategy.createForBlockStates(Block.BLOCK_STATE_REGISTRY)), null);
		}
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				int kelpTop = ocean && random.nextInt(8) == 0 ? 46 + random.nextInt(14) : Integer.MIN_VALUE;
				int treeTop = !ocean && random.nextInt(40) == 0 ? 72 : Integer.MIN_VALUE;
				for (int y = -64; y <= MAX_Y; y++) {
					BlockState state = block(random, y, ocean, kelpTop, treeTop);
					if (!state.isAir()) {
						sections[(y >> 4) - MIN_SECTION_Y].setBlockState(x, y & 15, z, state, false);
					}
				}
			}
		}
		return sections;
	}

	private static BlockState block(Random random, int y, boolean ocean, int kelpTop, int treeTop) {
		int roll = random.nextInt(10000);
		if (y == -64 || y < -60 && roll < 5000) {
			return Blocks.BEDROCK.defaultBlockState();
		}
		if (y < 0) {
			if (roll < 500) {
				return y < -54 && roll < 200 ? Blocks.LAVA.defaultBlockState() : Blocks.AIR.defaultBlockState();
			}
			if (roll < 700) {
				return DEEP_ORES[roll % DEEP_ORES.length];
			}
			if (roll < 1200) {
				return Blocks.TUFF.defaultBlockState();
			}
			if (roll < 1300) {
				return Blocks.GRAVEL.defaultBlockState();
			}
			if (roll < 1350) {
				return Blocks.WATER.defaultBlockState();
			}
			if (roll == 1350) {
				return Blocks.CHEST.defaultBlockState();
			}
			if (roll == 1351) {
				return Blocks.OBSIDIAN.defaultBlockState();
			}
			return Blocks.DEEPSLATE.defaultBlockState();
		}
		if (y < 40) {
			if (roll < 500) {
				return Blocks.AIR.defaultBlockState();
			}
			if (roll < 700) {
				return ORES[roll % ORES.length];
			}
			if (roll < 1500) {
				return STONES[roll % STONES.length];
			}
			if (roll < 1700) {
				return Blocks.GRAVEL.defaultBlockState();
			}
			if (roll < 1900) {
				return Blocks.DIRT.defaultBlockState();
			}
			if (roll < 1950) {
				return Blocks.WATER.defaultBlockState();
			}
			if (roll == 1950) {
				return Blocks.RAIL.defaultBlockState();
			}
			if (roll == 1951) {
				return Blocks.OAK_FENCE.defaultBlockState();
			}
			return Blocks.STONE.defaultBlockState();
		}
		if (ocean) {
			if (y < 45) {
				return roll < 7000 ? Blocks.SAND.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
			}
			if (y < 63) {
				if (y < kelpTop) {
					return Blocks.KELP_PLANT.defaultBlockState();
				}
				if (y == kelpTop) {
					return Blocks.KELP.defaultBlockState();
				}
				if (y == 45 && roll < 300) {
					return Blocks.SEAGRASS.defaultBlockState();
				}
				return Blocks.WATER.defaultBlockState();
			}
			return Blocks.AIR.defaultBlockState();
		}
		if (y < 63) {
			return roll < 300 ? Blocks.GRAVEL.defaultBlockState() : Blocks.STONE.defaultBlockState();
		}
		if (y < 67) {
			return Blocks.DIRT.defaultBlockState();
		}
		if (y == 67) {
			return Blocks.GRASS_BLOCK.defaultBlockState();
		}
		if (y < treeTop - 2) {
			return Blocks.OAK_LOG.defaultBlockState();
		}
		if (y <= treeTop) {
			return Blocks.OAK_LEAVES.defaultBlockState();
		}
		return Blocks.AIR.defaultBlockState();
	}
}
