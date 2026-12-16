package com.panyaaa256.periscan.scan;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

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
		for (int index : palette.indices()) {
			assertEquals(0, index);
		}
	}

	@Test
	void eachBlockGivesTheIndexOfItsState() {
		LevelChunkSection section = TestSections.empty();
		section.setBlockState(1, 2, 3, Blocks.STONE.defaultBlockState(), false);
		section.setBlockState(15, 15, 0, Blocks.OBSIDIAN.defaultBlockState(), false);
		section.setBlockState(0, 0, 15, Blocks.WATER.defaultBlockState(), false);

		SectionPalette palette = new SectionPalette();
		int size = palette.read(section);
		int[] indices = palette.indices();
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					BlockState state = palette.state(indices[SectionPalette.index(x, y, z)]);
					assertSame(section.getBlockState(x, y, z), state, "at " + x + " " + y + " " + z);
				}
			}
		}
		assertEquals(4, size);
	}

	@Test
	void aSectionWithTheGlobalPaletteIsReadBlockByBlock() {
		assertEquals(-1, new SectionPalette().read(TestSections.global()));
	}
}
