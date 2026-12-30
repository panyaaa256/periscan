package com.panyaaa256.periscan.scan;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/** What a scan covers: the perimeter between two corners (chunk coordinates, outermost rectangle) in a dimension. */
record ScanRegion(ResourceKey<Level> dimension, ChunkPos cornerA, ChunkPos cornerB) {
}
