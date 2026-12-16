package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.scan.FallingRunTracker.RunBlock;
import com.panyaaa256.periscan.scan.TestSections;
import com.panyaaa256.periscan.zone.ZoneLayout;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Chunks are stored as in the overworld (sections from Y -64), mostly from missing sections (air). */
class RunBlockCacheTest {
	private static final int MIN_SECTION_Y = -4;
	private static final int SECTIONS = 24;
	// Every block is kept.
	private static final List<ZoneLayout.Rect> EVERYWHERE = List.of(new ZoneLayout.Rect(-1000, -1000, 1000, 1000));

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static RunBlockCache cacheWithChunk(int chunkX, int chunkZ) {
		RunBlockCache cache = new RunBlockCache(-59, 128, EVERYWHERE);
		cache.storeChunk(chunkX, chunkZ, new LevelChunkSection[SECTIONS], MIN_SECTION_Y);
		return cache;
	}

	@Test
	void missingSectionsAreAir() {
		RunBlockCache cache = cacheWithChunk(-2, 3);
		assertEquals(RunBlock.SKIPS, cache.at(-32, -59, 48));
		assertEquals(RunBlock.SKIPS, cache.at(-17, 128, 63));
	}

	@Test
	void updatesKeepTheirOwnPosition() {
		RunBlockCache cache = cacheWithChunk(-2, 3);
		cache.update(-31, 10, 50, Blocks.SAND.defaultBlockState());
		cache.update(-30, 10, 50, Blocks.STONE.defaultBlockState());
		cache.update(-31, 11, 50, Blocks.GRAVEL.defaultBlockState());

		assertEquals(RunBlock.COUNTS, cache.at(-31, 10, 50));
		assertEquals(RunBlock.BREAKS, cache.at(-30, 10, 50));
		assertEquals(RunBlock.COUNTS, cache.at(-31, 11, 50));
		assertEquals(RunBlock.SKIPS, cache.at(-32, 10, 50), "neighbors are untouched");

		cache.update(-31, 10, 50, Blocks.AIR.defaultBlockState());
		assertEquals(RunBlock.SKIPS, cache.at(-31, 10, 50));
		assertEquals(RunBlock.BREAKS, cache.at(-30, 10, 50));
	}

	@Test
	void unknownChunksAndHeightsGiveNull() {
		RunBlockCache cache = cacheWithChunk(0, 0);
		assertNull(cache.at(16, 10, 0), "chunk not stored");
		assertNull(cache.at(0, -60, 0), "below the scanned height");
		assertNull(cache.at(0, 129, 0), "above the scanned height");

		// Updates outside the stored chunks or height change nothing.
		cache.update(16, 10, 0, Blocks.SAND.defaultBlockState());
		cache.update(0, 129, 0, Blocks.SAND.defaultBlockState());
		assertNull(cache.at(16, 10, 0));
	}

	@Test
	void storedBlocksAreThoseOfTheSections() {
		// Section 0 (Y -64..-49): mixed blocks; 1: global palette; 2: all stone;
		// 3: all water; 4: empty; the rest missing.
		LevelChunkSection[] sections = new LevelChunkSection[SECTIONS];
		BlockState[] mixed = {Blocks.SAND.defaultBlockState(), Blocks.STONE.defaultBlockState(),
				Blocks.AIR.defaultBlockState(), Blocks.WATER.defaultBlockState(), Blocks.GRAVEL.defaultBlockState()};
		sections[0] = TestSections.empty();
		Random random = new Random(7);
		for (int i = 0; i < 1500; i++) {
			sections[0].setBlockState(random.nextInt(16), random.nextInt(16), random.nextInt(16),
					mixed[random.nextInt(mixed.length)], false);
		}
		sections[1] = TestSections.global();
		sections[2] = filled(Blocks.STONE.defaultBlockState());
		sections[3] = filled(Blocks.WATER.defaultBlockState());
		sections[4] = TestSections.empty();
		RunBlockCache cache = new RunBlockCache(-64, 319, EVERYWHERE);
		cache.storeChunk(1, -1, sections, MIN_SECTION_Y);

		for (int y = -64; y < 16; y++) {
			LevelChunkSection section = sections[(y >> 4) - MIN_SECTION_Y];
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					RunBlock expected = section == null ? RunBlock.SKIPS
							: RunBlock.of(section.getBlockState(x, y & 15, z));
					assertEquals(expected, cache.at(16 + x, y, -16 + z), x + " " + y + " " + z);
				}
			}
		}
	}

	@Test
	void anUpdateChangesOnlyItsOwnChunk() {
		// Every chunk's air sections start out alike: changing one block of one
		// chunk must leave the others as they were.
		RunBlockCache cache = new RunBlockCache(-64, 319, EVERYWHERE);
		LevelChunkSection[] sections = new LevelChunkSection[SECTIONS];
		sections[4] = filled(Blocks.STONE.defaultBlockState()); // Y 0..15
		cache.storeChunk(0, 0, sections, MIN_SECTION_Y);
		cache.storeChunk(1, 0, sections, MIN_SECTION_Y);
		cache.update(3, 0, 3, Blocks.SAND.defaultBlockState());
		cache.update(3, 100, 3, Blocks.SAND.defaultBlockState());

		assertEquals(RunBlock.COUNTS, cache.at(3, 0, 3));
		assertEquals(RunBlock.COUNTS, cache.at(3, 100, 3));
		assertEquals(RunBlock.BREAKS, cache.at(4, 0, 3));
		assertEquals(RunBlock.BREAKS, cache.at(19, 0, 3));
		assertEquals(RunBlock.SKIPS, cache.at(19, 100, 3));
		cache.storeChunk(2, 0, sections, MIN_SECTION_Y);
		assertEquals(RunBlock.BREAKS, cache.at(35, 0, 3));
		assertEquals(RunBlock.SKIPS, cache.at(35, 100, 3));
	}

	@Test
	void onlyTheBlocksOfTheAreasAreKept() {
		// A strip along X over z 2..4 and one along Z over x 30..31: chunk (1, 0)
		// keeps the box x 16..31, z 0..4 (the second strip runs on to z 20).
		RunBlockCache cache = new RunBlockCache(-64, 319,
				List.of(new ZoneLayout.Rect(0, 2, 31, 4), new ZoneLayout.Rect(30, 0, 31, 20)));
		LevelChunkSection[] sections = new LevelChunkSection[SECTIONS];
		sections[4] = filled(Blocks.SAND.defaultBlockState()); // Y 0..15
		for (int chunkX = 0; chunkX < 3; chunkX++) {
			cache.storeChunk(chunkX, 0, sections, MIN_SECTION_Y);
			cache.storeChunk(chunkX, 1, sections, MIN_SECTION_Y);
		}
		assertEquals(RunBlock.COUNTS, cache.at(0, 5, 2));
		assertEquals(RunBlock.COUNTS, cache.at(15, 5, 4));
		assertNull(cache.at(5, 5, 1), "outside the box of chunk (0, 0)");
		assertNull(cache.at(5, 5, 5), "outside the box of chunk (0, 0)");
		assertEquals(RunBlock.COUNTS, cache.at(20, 5, 0), "in the box of chunk (1, 0), around both strips");
		assertEquals(RunBlock.SKIPS, cache.at(31, 50, 15));
		assertEquals(RunBlock.COUNTS, cache.at(30, 5, 20));
		assertNull(cache.at(29, 5, 20), "outside the box of chunk (1, 1)");
		assertNull(cache.at(40, 5, 3), "chunk (2, 0) is outside the areas");

		cache.update(30, 5, 20, Blocks.STONE.defaultBlockState());
		cache.update(29, 5, 20, Blocks.STONE.defaultBlockState());
		assertEquals(RunBlock.BREAKS, cache.at(30, 5, 20));
		assertEquals(RunBlock.COUNTS, cache.at(31, 5, 20));
		assertNull(cache.at(29, 5, 20));
		assertEquals(RunBlock.COUNTS, cache.at(30, 5, 4), "other chunks keep their blocks");
	}

	@Test
	void sectionsWithoutAKindSaySo() {
		RunBlockCache cache = new RunBlockCache(-64, 319, EVERYWHERE);
		LevelChunkSection[] sections = new LevelChunkSection[SECTIONS];
		sections[4] = filled(Blocks.STONE.defaultBlockState()); // Y 0..15
		sections[5] = filled(Blocks.STONE.defaultBlockState()); // Y 16..31
		sections[5].setBlockState(3, 3, 3, Blocks.SAND.defaultBlockState(), false);
		cache.storeChunk(0, 0, sections, MIN_SECTION_Y);

		assertFalse(cache.mayHave(0, 5, 0, RunBlock.COUNTS));
		assertFalse(cache.mayHave(0, 5, 0, RunBlock.SKIPS));
		assertTrue(cache.mayHave(15, 15, 15, RunBlock.BREAKS));
		assertTrue(cache.mayHave(0, 20, 0, RunBlock.COUNTS));
		assertFalse(cache.mayHave(0, 40, 0, RunBlock.COUNTS), "air");
		assertTrue(cache.mayHave(16, 5, 0, RunBlock.COUNTS), "not stored: unknown");

		cache.update(2, 5, 2, Blocks.GRAVEL.defaultBlockState());
		assertTrue(cache.mayHave(0, 5, 0, RunBlock.COUNTS));
		assertTrue(cache.mayHave(0, 5, 0, RunBlock.BREAKS), "the rest of the section is still stone");
	}

	private static LevelChunkSection filled(BlockState state) {
		LevelChunkSection section = TestSections.empty();
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					section.setBlockState(x, y, z, state, false);
				}
			}
		}
		return section;
	}
}
