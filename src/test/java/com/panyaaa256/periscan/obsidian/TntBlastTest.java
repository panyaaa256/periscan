package com.panyaaa256.periscan.obsidian;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TntBlastTest {
	// The eater the prediction was worked out for primes its TNT 75 blocks above the plane.
	private static final double HEIGHT = TntBlast.explosionHeight(75);

	@Test
	void primedTntFallsAboutSeventyThreeBlocksBeforeExploding() {
		assertEquals(73.45, TntBlast.fallDistance(), 0.01);
		assertEquals(1.61, HEIGHT, 0.01);
	}

	@Test
	void deepestLayerFollowsTheResistance() {
		// Layers 0 and 1 are the plane of an eater digging two layers per pass.
		assertEquals(2, TntBlast.deepestLayer(HEIGHT, 6.0F)); // stone, deepslate, tuff
		assertEquals(3, TntBlast.deepestLayer(HEIGHT, 4.2F)); // smooth basalt
		assertEquals(3, TntBlast.deepestLayer(HEIGHT, 3.0F)); // ores
		assertEquals(4, TntBlast.deepestLayer(HEIGHT, 1.5F)); // amethyst
		assertEquals(4, TntBlast.deepestLayer(HEIGHT, 0.5F)); // dirt, sand
		assertEquals(4, TntBlast.deepestLayer(HEIGHT, 0.0F));
		assertEquals(-1, TntBlast.deepestLayer(HEIGHT, 1200.0F)); // obsidian
	}

	@Test
	void someResistanceIsTooMuchForAnyBlast() {
		assertTrue(TntBlast.canEverBreak(10.0F)); // creaking heart, the strongest vanilla block TNT breaks
		assertTrue(TntBlast.canEverBreak(17.0F));
		assertFalse(TntBlast.canEverBreak(17.1F));
		assertFalse(TntBlast.canEverBreak(50.0F)); // vault, trial spawner
		assertFalse(TntBlast.canEverBreak(1200.0F)); // obsidian
	}

	@Test
	void aHigherExplosionReachesLessDeep() {
		assertEquals(-1, TntBlast.deepestLayer(30, 0.0F));
		assertEquals(0, TntBlast.deepestLayer(4.0, 6.0F));
		assertEquals(-1, TntBlast.deepestLayer(4.5, 6.0F));
	}

	@Test
	void tntPrimedTooLowExplodesWhereItLands() {
		assertEquals(TntBlast.explosionHeight(0), TntBlast.explosionHeight(73));
		assertEquals(0.06125, TntBlast.explosionHeight(69), 1e-9);
	}
}
