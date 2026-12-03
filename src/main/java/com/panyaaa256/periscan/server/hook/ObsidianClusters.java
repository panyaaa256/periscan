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
 * cluster joins it, and joining can connect clusters into one. A cluster is
 * reported once nothing joined it for {@link Settings#settleTicks}, or once
 * {@link Settings#maxWaitTicks} passed since it started, so a cluster that
 * keeps growing is still reported. A reported cluster is kept for
 * {@link Settings#rememberTicks} after the later of its report and its last
 * growth; obsidian joining it in that time is not reported again.
 * <p>
 * Ticks are the server's tick count. Not thread safe; used on the server thread.
 */
public final class ObsidianClusters {
	/** The obsidian_appeared task options; times in game ticks. */
	public record Settings(int mergeDistance, int settleTicks, int maxWaitTicks, int rememberTicks) {
		public static final Settings DEFAULT = new Settings(3, 100, 600, 1200);
	}

	/**
	 * A cluster to report.
	 *
	 * @param center the obsidian block nearest the middle of the cluster's bounds
	 */
	public record Report(int count, BlockPos min, BlockPos max, BlockPos center) {
	}

	private static final class Cluster {
		final LongOpenHashSet positions = new LongOpenHashSet();
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		long firstTick;
		long lastTick;
		boolean reported;

		void add(int x, int y, int z) {
			positions.add(BlockPos.asLong(x, y, z));
			minX = Math.min(minX, x);
			minY = Math.min(minY, y);
			minZ = Math.min(minZ, z);
			maxX = Math.max(maxX, x);
			maxY = Math.max(maxY, y);
			maxZ = Math.max(maxZ, z);
		}

		boolean isNear(int x, int y, int z, int distance) {
			if (x < minX - distance || x > maxX + distance || y < minY - distance || y > maxY + distance
					|| z < minZ - distance || z > maxZ + distance) {
				return false;
			}
			for (LongIterator it = positions.iterator(); it.hasNext(); ) {
				long pos = it.nextLong();
				if (Math.abs(BlockPos.getX(pos) - x) <= distance && Math.abs(BlockPos.getY(pos) - y) <= distance
						&& Math.abs(BlockPos.getZ(pos) - z) <= distance) {
					return true;
				}
			}
			return false;
		}

		void absorb(Cluster other) {
			positions.addAll(other.positions);
			minX = Math.min(minX, other.minX);
			minY = Math.min(minY, other.minY);
			minZ = Math.min(minZ, other.minZ);
			maxX = Math.max(maxX, other.maxX);
			maxY = Math.max(maxY, other.maxY);
			maxZ = Math.max(maxZ, other.maxZ);
			firstTick = Math.min(firstTick, other.firstTick);
			lastTick = Math.max(lastTick, other.lastTick);
			reported |= other.reported;
		}

		Report report() {
			// The block nearest the middle, so a /tp to it lands on the cluster.
			double midX = (minX + maxX) / 2.0, midY = (minY + maxY) / 2.0, midZ = (minZ + maxZ) / 2.0;
			long best = 0;
			double bestDistance = Double.MAX_VALUE;
			for (LongIterator it = positions.iterator(); it.hasNext(); ) {
				long pos = it.nextLong();
				double dx = BlockPos.getX(pos) - midX, dy = BlockPos.getY(pos) - midY, dz = BlockPos.getZ(pos) - midZ;
				double distance = dx * dx + dy * dy + dz * dz;
				if (distance < bestDistance) {
					bestDistance = distance;
					best = pos;
				}
			}
			return new Report(positions.size(), new BlockPos(minX, minY, minZ), new BlockPos(maxX, maxY, maxZ),
					BlockPos.of(best));
		}
	}

	private final List<Cluster> clusters = new ArrayList<>();

	/** Adds obsidian formed at the position in the given tick. */
	public void add(BlockPos pos, long tick, Settings settings) {
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		Cluster joined = null;
		for (Iterator<Cluster> it = clusters.iterator(); it.hasNext(); ) {
			Cluster cluster = it.next();
			if (!cluster.isNear(x, y, z, settings.mergeDistance())) {
				continue;
			}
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
			joined.firstTick = tick;
			clusters.add(joined);
		}
		joined.add(x, y, z);
		joined.lastTick = tick;
	}

	/** The clusters due for a report in this tick (each only once), forgetting the expired ones. */
	public List<Report> poll(long tick, Settings settings) {
		List<Report> reports = new ArrayList<>();
		for (Iterator<Cluster> it = clusters.iterator(); it.hasNext(); ) {
			Cluster cluster = it.next();
			if (cluster.reported) {
				if (tick - cluster.lastTick >= settings.rememberTicks()) {
					it.remove();
				}
			} else if (tick - cluster.lastTick >= settings.settleTicks()
					|| tick - cluster.firstTick >= settings.maxWaitTicks()) {
				reports.add(cluster.report());
				cluster.reported = true;
				cluster.lastTick = tick;
			}
		}
		return reports;
	}

	/** Whether no cluster is waiting or remembered. */
	public boolean isEmpty() {
		return clusters.isEmpty();
	}
}
