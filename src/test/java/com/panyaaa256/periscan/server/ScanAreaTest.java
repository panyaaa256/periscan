package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.persist.PeriProfile;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class ScanAreaTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	private static ScanArea requested(ChunkPos a, ChunkPos b) {
		return ScanArea.of(new ScanStartPayload(1, Level.OVERWORLD, a, b, null));
	}

	@Test
	void aRequestHasTheAreaOfItsProfileWhicheverCornersItGives() {
		PeriProfile profile = new PeriProfile("a", -3, 2, 4, 9, "minecraft:overworld", null);
		ScanArea area = ScanArea.of(Level.OVERWORLD, profile);
		assertEquals(area, requested(new ChunkPos(-3, 2), new ChunkPos(4, 9)));
		assertEquals(area, requested(new ChunkPos(4, 2), new ChunkPos(-3, 9)));
	}

	@Test
	void anotherAreaOrDimensionIsNotEqual() {
		ScanArea area = requested(new ChunkPos(0, 0), new ChunkPos(2, 2));
		assertNotEquals(area, requested(new ChunkPos(0, 0), new ChunkPos(2, 3)));
		assertNotEquals(area, new ScanArea(Level.NETHER, 0, 0, 2, 2));
	}
}
