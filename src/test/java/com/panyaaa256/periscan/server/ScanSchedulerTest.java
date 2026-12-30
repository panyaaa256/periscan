package com.panyaaa256.periscan.server;

import net.minecraft.server.MinecraftServer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanSchedulerTest {
	/** Scans the given number of chunks at once, and remembers its deadlines. */
	private static final class FakeScan implements ScanWork {
		private final int chunks;
		private final List<Long> deadlines = new ArrayList<>();

		FakeScan(int chunks) {
			this.chunks = chunks;
		}

		@Override
		public boolean done() {
			return false;
		}

		@Override
		public int scanSome(MinecraftServer server, long deadline) {
			deadlines.add(deadline);
			return chunks;
		}
	}

	@Test
	void eachScanGetsAnEvenShareOfTheTimeLeft() {
		FakeScan first = new FakeScan(3);
		FakeScan second = new FakeScan(4);
		long end = System.nanoTime() + TimeUnit.HOURS.toNanos(1);
		assertEquals(7, ScanScheduler.scanShares(null, List.of(first, second), end));
		long left = end - first.deadlines.get(0);
		assertTrue(left > TimeUnit.MINUTES.toNanos(25), "the first leaves about half: " + left);
		assertEquals(end, second.deadlines.get(0), "the last may use all that is left");
	}

	@Test
	void nothingIsScannedWithoutTime() {
		FakeScan scan = new FakeScan(3);
		assertEquals(0, ScanScheduler.scanShares(null, List.of(scan), System.nanoTime() - 1));
		assertEquals(List.of(), scan.deadlines);
	}
}
