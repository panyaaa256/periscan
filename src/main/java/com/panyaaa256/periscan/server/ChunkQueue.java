package com.panyaaa256.periscan.server;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.zone.ZoneLayout;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;

/**
 * The chunks a scan has yet to take (ChunkPos longs): those of a layout, in
 * the order of {@link ZoneLayout#chunks()}, worked out one at a time as they
 * are reached rather than listed up front (a large region has hundreds of
 * thousands), with the chunks put back in front of them or after them.
 */
final class ChunkQueue {
	private final ZoneLayout layout;
	private final int minX;
	private final int maxX;
	private final int minZ;
	private final int maxZ;
	// The layout's chunk to look at next; past maxX once every one was.
	private int nextX;
	private int nextZ;
	private final LongArrayFIFOQueue front = new LongArrayFIFOQueue();
	private final LongArrayFIFOQueue back = new LongArrayFIFOQueue();

	ChunkQueue(ZoneLayout layout) {
		this.layout = layout;
		ZoneLayout.Rect bounds = layout.scanBounds();
		boolean any = bounds.valid();
		this.minX = any ? bounds.minX() >> 4 : 0;
		this.maxX = any ? bounds.maxX() >> 4 : -1;
		this.minZ = any ? bounds.minZ() >> 4 : 0;
		this.maxZ = any ? bounds.maxZ() >> 4 : -1;
		this.nextX = minX;
		this.nextZ = minZ;
		skipToLayoutChunk();
	}

	boolean isEmpty() {
		return front.isEmpty() && nextX > maxX && back.isEmpty();
	}

	/** The chunk next in turn; the queue must not be empty. */
	long first() {
		if (!front.isEmpty()) {
			return front.firstLong();
		}
		return nextX <= maxX ? ChunkPosCompat.chunkKey(nextX, nextZ) : back.firstLong();
	}

	/** Takes the chunk next in turn; the queue must not be empty. */
	long dequeue() {
		if (!front.isEmpty()) {
			return front.dequeueLong();
		}
		if (nextX > maxX) {
			return back.dequeueLong();
		}
		long key = ChunkPosCompat.chunkKey(nextX, nextZ);
		advance();
		skipToLayoutChunk();
		return key;
	}

	/** Puts the chunk before every other. */
	void enqueueFirst(long chunkKey) {
		front.enqueueFirst(chunkKey);
	}

	/** Puts the chunk after every other. */
	void enqueue(long chunkKey) {
		back.enqueue(chunkKey);
	}

	private void advance() {
		if (++nextZ > maxZ) {
			nextZ = minZ;
			nextX++;
		}
	}

	private void skipToLayoutChunk() {
		while (nextX <= maxX && !layout.intersectsChunk(nextX, nextZ)) {
			advance();
		}
	}
}
