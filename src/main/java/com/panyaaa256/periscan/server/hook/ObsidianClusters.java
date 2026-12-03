package com.panyaaa256.periscan.server.hook;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Groups the obsidian formed in one profile into clusters, so that a lava lake
 * turning to obsidian is reported once rather than once per block.
 * <p>
 * Obsidian within {@link Settings#mergeDistance} blocks (on every axis) of a
 * cluster joins it, and joining can connect clusters into one. A cluster's
 * obsidian not yet reported is reported once none joined it for
 * {@link Settings#settleTicks}, or once {@link Settings#maxWaitTicks} passed
 * since the first of it formed, so a cluster that keeps growing is still
 * reported. Obsidian forming next to reported obsidian is not reported again;
 * a waiting cluster that gets connected to a reported one is still reported.
 * A cluster with nothing waiting is kept for {@link Settings#rememberTicks}
 * after the later of its last report and its last growth.
 * <p>
 * Ticks are the server's tick count. Not thread safe; used on the server thread.
 */
public final class ObsidianClusters {
	/** The obsidian_appeared task options; times in game ticks. */
	public record Settings(int mergeDistance, int settleTicks, int maxWaitTicks, int rememberTicks) {
		public static final Settings DEFAULT = new Settings(3, 100, 600, 1200);
	}

	/**
	 * Obsidian to report: the cluster's obsidian not reported before.
	 *
	 * @param center the obsidian block nearest the middle of the bounds
	 */
	public record Report(int count, BlockPos min, BlockPos max, BlockPos center) {
	}

	private static final class Cluster {
		/** Obsidian already reported, or formed next to reported obsidian. */
		final LongOpenHashSet reported = new LongOpenHashSet();
		/** Obsidian waiting to be reported. */
		final LongOpenHashSet waiting = new LongOpenHashSet();
		// The bounds of both sets, to skip far clusters quickly.
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		/** When the first and the last waiting obsidian formed; meaningful while some is waiting. */
		long waitingFirstTick;
		long waitingLastTick;
		/** The last growth or report. */
		long lastTick;

		void add(long pos, boolean nextToReported, long tick) {
			if (waiting.contains(pos)) {
				waitingLastTick = tick;
				lastTick = tick;
				return;
			}
			if (reported.contains(pos)) {
				lastTick = tick;
				return;
			}
			if (nextToReported) {
				reported.add(pos);
			} else {
				if (waiting.isEmpty()) {
					waitingFirstTick = tick;
				}
				waiting.add(pos);
				waitingLastTick = tick;
			}
			int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
			minX = Math.min(minX, x);
			minY = Math.min(minY, y);
			minZ = Math.min(minZ, z);
			maxX = Math.max(maxX, x);
			maxY = Math.max(maxY, y);
			maxZ = Math.max(maxZ, z);
			lastTick = tick;
		}

		boolean inReach(int x, int y, int z, int distance) {
			return x >= minX - distance && x <= maxX + distance && y >= minY - distance && y <= maxY + distance
					&& z >= minZ - distance && z <= maxZ + distance;
		}

		void absorb(Cluster other) {
			reported.addAll(other.reported);
			if (!other.waiting.isEmpty()) {
				if (waiting.isEmpty()) {
					waitingFirstTick = other.waitingFirstTick;
					waitingLastTick = other.waitingLastTick;
				} else {
					waitingFirstTick = Math.min(waitingFirstTick, other.waitingFirstTick);
					waitingLastTick = Math.max(waitingLastTick, other.waitingLastTick);
				}
				waiting.addAll(other.waiting);
			}
			minX = Math.min(minX, other.minX);
			minY = Math.min(minY, other.minY);
			minZ = Math.min(minZ, other.minZ);
			maxX = Math.max(maxX, other.maxX);
			maxY = Math.max(maxY, other.maxY);
			maxZ = Math.max(maxZ, other.maxZ);
			lastTick = Math.max(lastTick, other.lastTick);
		}

		/** Reports the waiting obsidian and moves it to the reported. */
		Report report(long tick) {
			int loX = Integer.MAX_VALUE, loY = Integer.MAX_VALUE, loZ = Integer.MAX_VALUE;
			int hiX = Integer.MIN_VALUE, hiY = Integer.MIN_VALUE, hiZ = Integer.MIN_VALUE;
			for (LongIterator it = waiting.iterator(); it.hasNext(); ) {
				long pos = it.nextLong();
				int x = BlockPos.getX(pos), y = BlockPos.getY(pos), z = BlockPos.getZ(pos);
				loX = Math.min(loX, x);
				loY = Math.min(loY, y);
				loZ = Math.min(loZ, z);
				hiX = Math.max(hiX, x);
				hiY = Math.max(hiY, y);
				hiZ = Math.max(hiZ, z);
			}
			// The block nearest the middle, so a /tp to it lands on the obsidian.
			double midX = (loX + hiX) / 2.0, midY = (loY + hiY) / 2.0, midZ = (loZ + hiZ) / 2.0;
			long best = 0;
			double bestDistance = Double.MAX_VALUE;
			for (LongIterator it = waiting.iterator(); it.hasNext(); ) {
				long pos = it.nextLong();
				double dx = BlockPos.getX(pos) - midX, dy = BlockPos.getY(pos) - midY, dz = BlockPos.getZ(pos) - midZ;
				double distance = dx * dx + dy * dy + dz * dz;
				if (distance < bestDistance) {
					bestDistance = distance;
					best = pos;
				}
			}
			Report report = new Report(waiting.size(), new BlockPos(loX, loY, loZ), new BlockPos(hiX, hiY, hiZ),
					BlockPos.of(best));
			reported.addAll(waiting);
			waiting.clear();
			lastTick = tick;
			return report;
		}
	}

	private static boolean anyNear(LongOpenHashSet positions, int x, int y, int z, int distance) {
		for (LongIterator it = positions.iterator(); it.hasNext(); ) {
			long pos = it.nextLong();
			if (Math.abs(BlockPos.getX(pos) - x) <= distance && Math.abs(BlockPos.getY(pos) - y) <= distance
					&& Math.abs(BlockPos.getZ(pos) - z) <= distance) {
				return true;
			}
		}
		return false;
	}

	private final List<Cluster> clusters = new ArrayList<>();

	/** Adds obsidian formed at the position in the given tick. */
	public void add(BlockPos pos, long tick, Settings settings) {
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		int distance = settings.mergeDistance();
		Cluster joined = null;
		boolean nextToReported = false;
		for (Iterator<Cluster> it = clusters.iterator(); it.hasNext(); ) {
			Cluster cluster = it.next();
			if (!cluster.inReach(x, y, z, distance)) {
				continue;
			}
			boolean nearReported = anyNear(cluster.reported, x, y, z, distance);
			if (!nearReported && !anyNear(cluster.waiting, x, y, z, distance)) {
				continue;
			}
			nextToReported |= nearReported;
			if (joined == null) {
				joined = cluster;
			} else {
				// The new block connects two clusters.
				joined.absorb(cluster);
				it.remove();
			}
		}
		if (joined == null) {
			joined = new Cluster();
			clusters.add(joined);
		}
		joined.add(pos.asLong(), nextToReported, tick);
	}

	/** The obsidian due for a report in this tick (each only once), forgetting the expired clusters. */
	public List<Report> poll(long tick, Settings settings) {
		List<Report> reports = new ArrayList<>();
		for (Iterator<Cluster> it = clusters.iterator(); it.hasNext(); ) {
			Cluster cluster = it.next();
			if (!cluster.waiting.isEmpty()) {
				if (tick - cluster.waitingLastTick >= settings.settleTicks()
						|| tick - cluster.waitingFirstTick >= settings.maxWaitTicks()) {
					reports.add(cluster.report(tick));
				}
			} else if (tick - cluster.lastTick >= settings.rememberTicks()) {
				it.remove();
			}
		}
		return reports;
	}

	/** Whether no cluster is waiting or remembered. */
	public boolean isEmpty() {
		return clusters.isEmpty();
	}
}
