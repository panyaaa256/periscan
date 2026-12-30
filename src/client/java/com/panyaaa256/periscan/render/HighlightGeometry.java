package com.panyaaa256.periscan.render;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;

import java.util.Arrays;

/**
 * Turns the highlighted blocks of one chunk into the faces and outline lines
 * worth drawing. Pure geometry, no rendering classes, so it can be tested.
 *
 * <p>Blocks that touch inside one group are drawn as a single solid: a face
 * shared with another highlighted block is dropped, and so is every outline
 * edge that does not bend the surface (inside the solid, or flat across a
 * face). Faces side by side in one plane are joined into rectangles, and
 * collinear edges into one long line, as every vertex is sent each frame.
 */
public final class HighlightGeometry {
	public static final int DOWN = 0;
	public static final int UP = 1;
	public static final int NORTH = 2; // -z
	public static final int SOUTH = 3; // +z
	public static final int WEST = 4; // -x
	public static final int EAST = 5; // +x

	/** Number of ints per face in {@link Mesh#faces}: x, y, z of its four corners, in drawing order. */
	public static final int FACE_STRIDE = 12;
	/** Number of ints per line in {@link Mesh#lines}: x0, y0, z0, x1, y1, z1. */
	public static final int LINE_STRIDE = 6;

	// The blocks are looked up in a grid of the chunk and one block around it,
	// so neighbours are plain array reads. Cells are ordered by y, then z, then x.
	private static final int WIDTH = 18;
	private static final int STEP_X = 1;
	private static final int STEP_Z = WIDTH;
	private static final int STEP_Y = WIDTH * WIDTH;
	private static final int[] AXIS_STEPS = {STEP_X, STEP_Y, STEP_Z};

	/** Cell step to the neighbour the face of each direction looks at. */
	private static final int[] FACE_STEPS = {-STEP_Y, STEP_Y, -STEP_Z, STEP_Z, -STEP_X, STEP_X};
	/** The axes (0 x, 1 y, 2 z) each direction's faces are joined along, the lower cell step first. */
	private static final int[][] FACE_AXES = {{0, 2}, {0, 2}, {0, 1}, {0, 1}, {2, 1}, {2, 1}};
	/**
	 * The corners of each direction's face, in drawing order: bit 0 set for the
	 * high x, bit 1 for the high y, bit 2 for the high z.
	 */
	private static final int[][] FACE_CORNERS = {
			{0b000, 0b001, 0b101, 0b100},
			{0b010, 0b110, 0b111, 0b011},
			{0b000, 0b010, 0b011, 0b001},
			{0b100, 0b101, 0b111, 0b110},
			{0b000, 0b100, 0b110, 0b010},
			{0b001, 0b011, 0b111, 0b101}
	};

	/**
	 * The shape of one chunk, as block corners in world coordinates, and the box
	 * around its blocks (the high sides are the far corners, not the last blocks).
	 */
	public record Mesh(int[] faces, int[] lines, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
		public static final Mesh EMPTY = new Mesh(new int[0], new int[0], 0, 0, 0, 0, 0, 0);

		public boolean isEmpty() {
			return faces.length == 0 && lines.length == 0;
		}

		public int faceCount() {
			return faces.length / FACE_STRIDE;
		}

		public int lineCount() {
			return lines.length / LINE_STRIDE;
		}
	}

	private HighlightGeometry() {
	}

	/**
	 * Builds the mesh for the blocks of one chunk.
	 *
	 * @param chunkBlocks the group's blocks (BlockPos longs) inside the chunk
	 * @param allBlocks   every block of the same group, including neighbouring chunks,
	 *                    so faces and edges at the chunk border are judged correctly
	 */
	public static Mesh build(LongSet chunkBlocks, LongSet allBlocks) {
		if (chunkBlocks == null || chunkBlocks.isEmpty()) {
			return Mesh.EMPTY;
		}
		return new Builder(chunkBlocks, allBlocks).build();
	}

	private static final class Builder {
		private final LongSet allBlocks;
		// World coordinates of the grid's first cell.
		private final int originX;
		private final int originY;
		private final int originZ;
		private int minX = Integer.MAX_VALUE;
		private int minY = Integer.MAX_VALUE;
		private int minZ = Integer.MAX_VALUE;
		private int maxX = Integer.MIN_VALUE;
		private int maxY = Integer.MIN_VALUE;
		private int maxZ = Integer.MIN_VALUE;
		private final boolean[] occupied;
		// Cells of the chunk's blocks, in ascending order.
		private final int[] cells;

		Builder(LongSet chunkBlocks, LongSet allBlocks) {
			this.allBlocks = allBlocks;
			LongIterator it = chunkBlocks.iterator();
			while (it.hasNext()) {
				long pos = it.nextLong();
				int x = BlockPos.getX(pos);
				int y = BlockPos.getY(pos);
				int z = BlockPos.getZ(pos);
				minX = Math.min(minX, x);
				minY = Math.min(minY, y);
				minZ = Math.min(minZ, z);
				maxX = Math.max(maxX, x);
				maxY = Math.max(maxY, y);
				maxZ = Math.max(maxZ, z);
			}
			originX = (minX & ~15) - 1;
			originY = minY - 1;
			originZ = (minZ & ~15) - 1;
			// One layer below the blocks and one above.
			occupied = new boolean[(maxY - minY + 3) * STEP_Y];
			cells = new int[chunkBlocks.size()];
			int count = 0;
			it = chunkBlocks.iterator();
			while (it.hasNext()) {
				long pos = it.nextLong();
				int x = BlockPos.getX(pos);
				int y = BlockPos.getY(pos);
				int z = BlockPos.getZ(pos);
				int cell = (y - originY) * STEP_Y + (z - originZ) * STEP_Z + (x - originX);
				occupied[cell] = true;
				cells[count++] = cell;
				addNeighbours(x, y, z, cell);
			}
			Arrays.sort(cells);
		}

		/** Fills in the cells around the block that belong to other chunks. */
		private void addNeighbours(int x, int y, int z, int cell) {
			int dx = (x & 15) == 0 ? -1 : (x & 15) == 15 ? 1 : 0;
			int dz = (z & 15) == 0 ? -1 : (z & 15) == 15 ? 1 : 0;
			if (dx != 0) {
				for (int side = -1; side <= 1; side++) {
					addColumn(x + dx, y, z + side, cell + dx * STEP_X + side * STEP_Z);
				}
			}
			if (dz != 0) {
				for (int side = -1; side <= 1; side++) {
					addColumn(x + side, y, z + dz, cell + side * STEP_X + dz * STEP_Z);
				}
			}
		}

		private void addColumn(int x, int y, int z, int cell) {
			for (int dy = -1; dy <= 1; dy++) {
				int at = cell + dy * STEP_Y;
				if (!occupied[at] && allBlocks.contains(BlockPos.asLong(x, y + dy, z))) {
					occupied[at] = true;
				}
			}
		}

		Mesh build() {
			IntArrayList faces = new IntArrayList();
			// Cells whose face in the direction is not in a rectangle yet.
			boolean[] open = new boolean[occupied.length];
			for (int dir = 0; dir < FACE_STEPS.length; dir++) {
				addFaces(dir, open, faces);
			}
			IntArrayList lines = new IntArrayList();
			for (int axis = 0; axis < AXIS_STEPS.length; axis++) {
				addLines(axis, open, lines);
			}
			return new Mesh(faces.toIntArray(), lines.toIntArray(), minX, minY, minZ, maxX + 1, maxY + 1, maxZ + 1);
		}

		/** Joins the direction's faces into rectangles. Leaves {@code open} all false, as it was. */
		private void addFaces(int dir, boolean[] open, IntArrayList out) {
			int outward = FACE_STEPS[dir];
			for (int cell : cells) {
				open[cell] = !occupied[cell + outward];
			}
			int axisU = FACE_AXES[dir][0];
			int axisV = FACE_AXES[dir][1];
			int stepU = AXIS_STEPS[axisU];
			int stepV = AXIS_STEPS[axisV];
			// In ascending order, the first open cell met is the low corner of its rectangle.
			for (int cell : cells) {
				if (!open[cell]) {
					continue;
				}
				// The cells around the grid's chunk are never open, so both walks end inside it.
				int lengthU = 1;
				while (open[cell + lengthU * stepU]) {
					lengthU++;
				}
				int lengthV = 1;
				while (isOpen(open, cell + lengthV * stepV, stepU, lengthU)) {
					lengthV++;
				}
				for (int v = 0; v < lengthV; v++) {
					for (int u = 0; u < lengthU; u++) {
						open[cell + v * stepV + u * stepU] = false;
					}
				}
				addRectangle(dir, cell, size(0, axisU, lengthU, axisV, lengthV),
						size(1, axisU, lengthU, axisV, lengthV), size(2, axisU, lengthU, axisV, lengthV), out);
			}
		}

		private static boolean isOpen(boolean[] open, int from, int step, int length) {
			for (int i = 0; i < length; i++) {
				if (!open[from + i * step]) {
					return false;
				}
			}
			return true;
		}

		/** Blocks the rectangle covers along the axis. */
		private static int size(int axis, int axisU, int lengthU, int axisV, int lengthV) {
			return axis == axisU ? lengthU : axis == axisV ? lengthV : 1;
		}

		private void addRectangle(int dir, int cell, int sizeX, int sizeY, int sizeZ, IntArrayList out) {
			int x = x(cell);
			int y = y(cell);
			int z = z(cell);
			for (int corner : FACE_CORNERS[dir]) {
				out.add((corner & 0b001) != 0 ? x + sizeX : x);
				out.add((corner & 0b010) != 0 ? y + sizeY : y);
				out.add((corner & 0b100) != 0 ? z + sizeZ : z);
			}
		}

		/**
		 * Adds the bending edges along the axis that this chunk's blocks are
		 * responsible for. Each edge has four cells around it; the occupied cell
		 * with the lowest index emits it, so it is emitted once even when those
		 * cells span chunks. An edge is named by its low end, the low corner of a
		 * cell. Leaves {@code edges} all false, as it was.
		 */
		private void addLines(int axis, boolean[] edges, IntArrayList out) {
			int stepU = axis == 0 ? STEP_Y : STEP_X;
			int stepV = axis == 2 ? STEP_Y : STEP_Z;
			IntArrayList found = new IntArrayList();
			for (int cell : cells) {
				for (int ev = 0; ev < 2; ev++) {
					for (int eu = 0; eu < 2; eu++) {
						int edge = cell + eu * stepU + ev * stepV;
						int mask = cellMask(edge, stepU, stepV);
						// Index u + 2v of this block around the edge: the edge sits on the
						// block's high side (offset 1) when the block is the lower cell (u = 0).
						int ownIndex = (1 - eu) + 2 * (1 - ev);
						if ((mask & ((1 << ownIndex) - 1)) == 0 && bends(mask)) {
							edges[edge] = true;
							found.add(edge);
						}
					}
				}
			}
			// Edges that continue each other along the axis become one line.
			int step = AXIS_STEPS[axis];
			for (int i = 0; i < found.size(); i++) {
				int edge = found.getInt(i);
				if (edges[edge - step]) {
					continue; // not the start of a run
				}
				int length = 1;
				while (edges[edge + length * step]) {
					length++;
				}
				int x = x(edge);
				int y = y(edge);
				int z = z(edge);
				out.add(x);
				out.add(y);
				out.add(z);
				out.add(axis == 0 ? x + length : x);
				out.add(axis == 1 ? y + length : y);
				out.add(axis == 2 ? z + length : z);
			}
			for (int i = 0; i < found.size(); i++) {
				edges[found.getInt(i)] = false;
			}
		}

		/** Occupancy of the four cells around the edge, bit u + 2v. */
		private int cellMask(int edge, int stepU, int stepV) {
			return (occupied[edge - stepU - stepV] ? 0b0001 : 0)
					| (occupied[edge - stepV] ? 0b0010 : 0)
					| (occupied[edge - stepU] ? 0b0100 : 0)
					| (occupied[edge] ? 0b1000 : 0);
		}

		/**
		 * An edge is part of the outline when the surface turns there: one or three
		 * cells occupied (a convex or concave corner) or two diagonal cells (the
		 * solids only touch along the edge). Zero or four cells is empty or inside,
		 * and two side-by-side cells make a flat surface.
		 */
		private static boolean bends(int mask) {
			int count = Integer.bitCount(mask);
			return count == 1 || count == 3 || mask == 0b1001 || mask == 0b0110;
		}

		private int x(int cell) {
			return originX + cell % STEP_Z;
		}

		private int y(int cell) {
			return originY + cell / STEP_Y;
		}

		private int z(int cell) {
			return originZ + cell % STEP_Y / STEP_Z;
		}
	}
}
