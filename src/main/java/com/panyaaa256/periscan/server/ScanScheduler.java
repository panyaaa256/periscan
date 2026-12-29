package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Locale;

/**
 * Shares out the time of a tick that scanning may use: how much there is, and
 * which scan gets how much of it. Knows the scans only as {@link ScanWork}.
 */
final class ScanScheduler {
	// Share of the time left until the next tick that scanning may use, shared
	// by all sessions. The rest stays for what the server does while it waits
	// (packets, chunk loading for the players).
	private static final double SCAN_BUDGET_SHARE = 0.6;
	// Time scanning may use when there is none left (an overloaded server, or
	// /tick sprint), so a scan still gets through.
	private static final long MIN_SCAN_BUDGET_NANOS = 1_000_000;
	// Ticks summed up in each timing line of the debug log.
	private static final int TIMING_LOG_TICKS = 20;

	// Scan timing since the last debug log line (see logTiming).
	private int timingTicks;
	private long timingBudgetNanos;
	private long timingUsedNanos;
	private int timingChunks;

	/** Moves the scans on within the tick's time: the first ones first, then the background ones with the time left. */
	void run(MinecraftServer server, List<ScanWork> first, List<ScanWork> background) {
		if (first.isEmpty() && background.isEmpty()) {
			return;
		}
		// The server has already moved its next tick time on when this runs at the end
		// of a tick (after the tick time is measured), and it compares it with
		// Util.getNanos(), which is System.nanoTime() unless something replaces it.
		long start = System.nanoTime();
		long budget = Math.max(MIN_SCAN_BUDGET_NANOS,
				(long) ((server.getNextTickTime() - start) * SCAN_BUDGET_SHARE));
		long end = start + budget;
		int chunks = scanShares(server, first, end) + scanShares(server, background, end);
		logTiming(budget, System.nanoTime() - start, chunks);
	}

	/**
	 * Gives each scan an even share of what is left of the time until end, so
	 * one large region does not keep the others waiting.
	 *
	 * @return the number of chunks scanned
	 */
	static int scanShares(MinecraftServer server, List<ScanWork> scans, long end) {
		int left = scans.size();
		int chunks = 0;
		for (ScanWork scan : scans) {
			long now = System.nanoTime();
			if (now >= end) {
				break;
			}
			chunks += scan.scanSome(server, now + (end - now) / left--);
		}
		return chunks;
	}

	/** Sums up the scan timing of the ticks that scanned, and logs it every TIMING_LOG_TICKS of them. */
	private void logTiming(long budget, long used, int chunks) {
		timingTicks++;
		timingBudgetNanos += budget;
		timingUsedNanos += used;
		timingChunks += chunks;
		if (timingTicks < TIMING_LOG_TICKS) {
			return;
		}
		if (PeriScan.LOGGER.isDebugEnabled()) {
			PeriScan.LOGGER.debug("PeriScan: last {} ticks: {} ms budget, {} ms used, {} chunks per tick on average",
					timingTicks,
					String.format(Locale.ROOT, "%.2f", timingBudgetNanos / 1e6 / timingTicks),
					String.format(Locale.ROOT, "%.2f", timingUsedNanos / 1e6 / timingTicks),
					String.format(Locale.ROOT, "%.1f", (double) timingChunks / timingTicks));
		}
		resetTiming();
	}

	/** Forgets the timing of the server that stopped. */
	void resetTiming() {
		timingTicks = 0;
		timingBudgetNanos = 0;
		timingUsedNanos = 0;
		timingChunks = 0;
	}
}
