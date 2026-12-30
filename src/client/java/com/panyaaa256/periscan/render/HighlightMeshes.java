package com.panyaaa256.periscan.render;

import com.panyaaa256.periscan.scan.ChunkIndexedPositions;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongConsumer;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the built mesh of every chunk of one highlight group and rebuilds only
 * the chunks that changed since the last {@link #update}. Colour is not part of
 * the cache; it is applied when drawing.
 */
final class HighlightMeshes {
	/** Decides whether a chunk's mesh is drawn, given the chunk's key. */
	@FunctionalInterface
	interface Filter {
		boolean test(long chunkKey, HighlightGeometry.Mesh mesh);
	}

	private final Long2ObjectOpenHashMap<HighlightGeometry.Mesh> meshes = new Long2ObjectOpenHashMap<>();
	private final List<HighlightGeometry.Mesh> selected = new ArrayList<>();
	private final LongConsumer rebuild = this::rebuild;
	// The set the meshes were built from; a different set means they are stale.
	private ChunkIndexedPositions source;
	private boolean needsFull = true;

	/**
	 * Brings the meshes up to date with the source. Once System.nanoTime()
	 * reaches the deadline, the chunks left keep the mesh they have, or none,
	 * until a later update.
	 */
	void update(ChunkIndexedPositions current, long deadline) {
		if (current != source) {
			source = current;
			needsFull = true;
		}
		if (needsFull) {
			needsFull = false;
			meshes.clear();
			source.markAllDirty();
		}
		source.drainDirty(rebuild, deadline);
	}

	private void rebuild(long chunkKey) {
		HighlightGeometry.Mesh mesh = HighlightGeometry.build(source.chunkPositions(chunkKey), source.positions());
		if (mesh.isEmpty()) {
			meshes.remove(chunkKey);
		} else {
			meshes.put(chunkKey, mesh);
		}
	}

	/** Drops all meshes (while nothing is drawn); the next update rebuilds everything. */
	void release() {
		selected.clear();
		if (!meshes.isEmpty() || !needsFull) {
			meshes.clear();
			needsFull = true;
		}
	}

	/** Picks the meshes the filter accepts as the ones to draw this frame. Returns whether there are any. */
	boolean select(Filter filter) {
		selected.clear();
		for (Long2ObjectMap.Entry<HighlightGeometry.Mesh> entry : meshes.long2ObjectEntrySet()) {
			if (filter.test(entry.getLongKey(), entry.getValue())) {
				selected.add(entry.getValue());
			}
		}
		return !selected.isEmpty();
	}

	/** The meshes picked by the last {@link #select}. Do not modify. */
	List<HighlightGeometry.Mesh> selected() {
		return selected;
	}
}
