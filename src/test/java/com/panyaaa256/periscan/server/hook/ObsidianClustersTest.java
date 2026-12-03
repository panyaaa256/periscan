package com.panyaaa256.periscan.server.hook;

import com.panyaaa256.periscan.server.hook.ObsidianClusters.Report;
import com.panyaaa256.periscan.server.hook.ObsidianClusters.Settings;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ObsidianClustersTest {
	// Merge within 3 blocks; report after 5 quiet ticks or 30 ticks; remember for 60.
	private static final Settings SETTINGS = new Settings(3, 5, 30, 60);

	private final ObsidianClusters clusters = new ObsidianClusters();

	private void add(int x, int y, int z, long tick) {
		clusters.add(new BlockPos(x, y, z), tick, SETTINGS);
	}

	@Test
	void aLakeIsReportedOnceWhenItSettles() {
		for (int x = 0; x < 10; x++) {
			add(x, 60, 0, x);
		}
		assertTrue(clusters.poll(13, SETTINGS).isEmpty());
		List<Report> reports = clusters.poll(14, SETTINGS);
		assertEquals(1, reports.size());
		assertEquals(10, reports.get(0).count());
		assertEquals(new BlockPos(0, 60, 0), reports.get(0).min());
		assertEquals(new BlockPos(9, 60, 0), reports.get(0).max());
		assertTrue(clusters.poll(15, SETTINGS).isEmpty());
	}

	@Test
	void theCenterIsAnObsidianBlock() {
		add(0, 60, 0, 0);
		add(3, 60, 0, 0);
		add(6, 60, 0, 0);
		add(6, 60, 3, 0);
		Report report = clusters.poll(5, SETTINGS).get(0);
		assertEquals(new BlockPos(3, 60, 0), report.center());
	}

	@Test
	void farApartObsidianIsReportedSeparately() {
		add(0, 60, 0, 0);
		add(4, 60, 0, 0);
		assertEquals(2, clusters.poll(5, SETTINGS).size());
	}

	@Test
	void aBlockBetweenTwoClustersJoinsThem() {
		add(0, 60, 0, 0);
		add(6, 60, 0, 0);
		add(3, 60, 0, 1);
		List<Report> reports = clusters.poll(6, SETTINGS);
		assertEquals(1, reports.size());
		assertEquals(3, reports.get(0).count());
	}

	@Test
	void aClusterThatKeepsGrowingIsReportedAtTheMaximumWait() {
		for (int tick = 0; tick < 30; tick++) {
			add(tick, 60, 0, tick);
			assertTrue(clusters.poll(tick, SETTINGS).isEmpty());
		}
		add(30, 60, 0, 30);
		assertEquals(31, clusters.poll(30, SETTINGS).get(0).count());
	}

	@Test
	void growthNextToAReportedClusterIsNotReportedAgain() {
		add(0, 60, 0, 0);
		assertEquals(1, clusters.poll(5, SETTINGS).size());
		add(2, 60, 0, 20);
		assertTrue(clusters.poll(40, SETTINGS).isEmpty());
	}

	@Test
	void waitingObsidianConnectedToAReportedClusterIsStillReported() {
		add(0, 60, 0, 0);
		assertEquals(1, clusters.poll(5, SETTINGS).size());
		// A second lake, out of reach of the first, waits to settle...
		add(6, 60, 0, 10);
		add(7, 60, 0, 10);
		// ...when a block within reach of both connects them. That block is next to
		// the reported obsidian, so only the second lake is reported.
		add(3, 60, 0, 11);
		assertTrue(clusters.poll(14, SETTINGS).isEmpty());
		List<Report> reports = clusters.poll(15, SETTINGS);
		assertEquals(1, reports.size());
		assertEquals(2, reports.get(0).count());
		assertEquals(new BlockPos(6, 60, 0), reports.get(0).min());
		assertEquals(new BlockPos(7, 60, 0), reports.get(0).max());
		assertTrue(clusters.poll(40, SETTINGS).isEmpty());
	}

	@Test
	void aReportedClusterIsForgottenAfterTheRememberTime() {
		add(0, 60, 0, 0);
		clusters.poll(5, SETTINGS);
		assertTrue(clusters.poll(64, SETTINGS).isEmpty());
		assertTrue(!clusters.isEmpty());
		clusters.poll(65, SETTINGS);
		assertTrue(clusters.isEmpty());
		add(1, 60, 0, 70);
		assertEquals(1, clusters.poll(75, SETTINGS).size());
	}

	@Test
	void theSameBlockTwiceCountsOnce() {
		add(0, 60, 0, 0);
		add(0, 60, 0, 1);
		assertEquals(1, clusters.poll(6, SETTINGS).get(0).count());
	}
}
