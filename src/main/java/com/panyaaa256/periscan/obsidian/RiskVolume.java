package com.panyaaa256.periscan.obsidian;

import java.util.Arrays;

/**
 * A box of blocks as {@link FluidClasses}, the input of {@link ObsidianRiskSolver}.
 * Blocks outside the box, and blocks never set, are {@link FluidClasses#UNKNOWN}.
 */
public final class RiskVolume {
	private final int minX;
	private final int minY;
	private final int minZ;
	private final int sizeX;
	private final int sizeY;
	private final int sizeZ;
	private final byte[] classes;

	public RiskVolume(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ) {
		if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0) {
			throw new IllegalArgumentException("empty volume");
		}
		this.minX = minX;
		this.minY = minY;
		this.minZ = minZ;
		this.sizeX = sizeX;
		this.sizeY = sizeY;
		this.sizeZ = sizeZ;
		this.classes = new byte[Math.multiplyExact(Math.multiplyExact(sizeX, sizeY), sizeZ)];
		Arrays.fill(classes, FluidClasses.UNKNOWN);
	}

	public int minX() {
		return minX;
	}

	public int minY() {
		return minY;
	}

	public int minZ() {
		return minZ;
	}

	public int maxX() {
		return minX + sizeX - 1;
	}

	public int maxY() {
		return minY + sizeY - 1;
	}

	public int maxZ() {
		return minZ + sizeZ - 1;
	}

	public int sizeX() {
		return sizeX;
	}

	public int sizeZ() {
		return sizeZ;
	}

	public boolean contains(int x, int y, int z) {
		return x >= minX && x < minX + sizeX && y >= minY && y < minY + sizeY && z >= minZ && z < minZ + sizeZ;
	}

	/** The class at the position; {@link FluidClasses#UNKNOWN} outside the box. */
	public byte get(int x, int y, int z) {
		return contains(x, y, z) ? classes[index(x, y, z)] : FluidClasses.UNKNOWN;
	}

	/** Sets the class at a position inside the box; positions outside are ignored. */
	public void set(int x, int y, int z, byte cls) {
		if (contains(x, y, z)) {
			classes[index(x, y, z)] = cls;
		}
	}

	/**
	 * Copies a column-major run of classes into the box: {@code source} holds
	 * the 16x16 columns of one chunk, layer by layer from {@code sourceMinY}
	 * (index {@code ((y - sourceMinY) << 8) | (z & 15) << 4 | (x & 15)}). The
	 * parts outside the box are skipped.
	 */
	public void putChunk(int chunkX, int chunkZ, int sourceMinY, byte[] source) {
		int layers = source.length >> 8;
		int baseX = chunkX << 4;
		int baseZ = chunkZ << 4;
		for (int layer = 0; layer < layers; layer++) {
			int y = sourceMinY + layer;
			if (y < minY || y >= minY + sizeY) {
				continue;
			}
			for (int dz = 0; dz < 16; dz++) {
				int z = baseZ + dz;
				if (z < minZ || z >= minZ + sizeZ) {
					continue;
				}
				for (int dx = 0; dx < 16; dx++) {
					int x = baseX + dx;
					if (x >= minX && x < minX + sizeX) {
						classes[index(x, y, z)] = source[(layer << 8) | (dz << 4) | dx];
					}
				}
			}
		}
	}

	private int index(int x, int y, int z) {
		return ((y - minY) * sizeZ + (z - minZ)) * sizeX + (x - minX);
	}
}
