package com.panyaaa256.periscan.scan;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The palette is read through PeriScan's access widener: these pin its layout for each Minecraft version. */
class SectionPaletteTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test
	void anEmptySectionHasOnlyAir() {
		SectionPalette palette = new SectionPalette();
		assertEquals(1, palette.read(TestSections.empty()));
		assertSame(Blocks.AIR.defaultBlockState(), palette.state(0));
		for (int index : palette.unpackIndices()) {
			assertEquals(0, index);
		}
	}

	@Test
	void eachBlockGivesTheIndexOfItsState() {
		LevelChunkSection section = TestSections.empty();
		section.setBlockState(1, 2, 3, Blocks.STONE.defaultBlockState(), false);
		section.setBlockState(15, 15, 0, Blocks.OBSIDIAN.defaultBlockState(), false);
		section.setBlockState(0, 0, 15, Blocks.WATER.defaultBlockState(), false);

		assertEquals(4, readsLikeTheSection(new SectionPalette(), section));
	}

	@Test
	void aSectionWithTheGlobalPaletteGetsAPaletteOfItsOwn() {
		// 600 states and air, more than a palette of the section's own holds.
		assertEquals(601, readsLikeTheSection(new SectionPalette(), TestSections.global()));
	}

	@Test
	void aPaletteReadsSectionsOfBothKindsOneAfterTheOther() {
		LevelChunkSection small = TestSections.empty();
		small.setBlockState(4, 5, 6, Blocks.STONE.defaultBlockState(), false);
		SectionPalette palette = new SectionPalette();
		assertEquals(2, readsLikeTheSection(palette, small));
		assertEquals(601, readsLikeTheSection(palette, TestSections.global()));
		assertEquals(2, readsLikeTheSection(palette, small));
	}

	/** Reads the section, checks that every block gives its state, and returns the size of the palette. */
	private static int readsLikeTheSection(SectionPalette palette, LevelChunkSection section) {
		int size = palette.read(section);
		int[] indices = palette.unpackIndices();
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					int index = indices[SectionPalette.index(x, y, z)];
					assertTrue(index >= 0 && index < size, "index " + index + " of a palette of " + size);
					assertSame(section.getBlockState(x, y, z), palette.state(index), "at " + x + " " + y + " " + z);
				}
			}
		}
		return size;
	}
}
