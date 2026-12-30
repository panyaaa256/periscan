package com.panyaaa256.periscan.render;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HighlightGeometryTest {
	private static LongOpenHashSet blocks(int... xyz) {
		LongOpenHashSet set = new LongOpenHashSet();
		for (int i = 0; i < xyz.length; i += 3) {
			set.add(BlockPos.asLong(xyz[i], xyz[i + 1], xyz[i + 2]));
		}
		return set;
	}

	private static LongOpenHashSet chunkOf(LongOpenHashSet all, int chunkX, int chunkZ) {
		LongOpenHashSet in = new LongOpenHashSet();
		for (long pos : all) {
			if ((BlockPos.getX(pos) >> 4) == chunkX && (BlockPos.getZ(pos) >> 4) == chunkZ) {
				in.add(pos);
			}
		}
		return in;
	}

	private static HighlightGeometry.Mesh build(LongOpenHashSet all) {
		return HighlightGeometry.build(all, all);
	}

	/** Total length of all lines, to compare shapes regardless of how runs are joined. */
	private static int lineLength(HighlightGeometry.Mesh mesh) {
		int total = 0;
		int[] l = mesh.lines();
		for (int i = 0; i < l.length; i += HighlightGeometry.LINE_STRIDE) {
			total += Math.abs(l[i + 3] - l[i]) + Math.abs(l[i + 4] - l[i + 1]) + Math.abs(l[i + 5] - l[i + 2]);
		}
		return total;
	}

	/**
	 * The unit block faces ("x,y,z,direction" of the block) the rectangles cover,
	 * told by where the corners are and which way they turn. No face is covered twice.
	 */
	private static Set<String> faceSet(HighlightGeometry.Mesh mesh) {
		Set<String> set = new HashSet<>();
		int[] f = mesh.faces();
		for (int i = 0; i < f.length; i += HighlightGeometry.FACE_STRIDE) {
			int[] low = new int[3];
			int[] high = new int[3];
			int[] normal = new int[3];
			for (int axis = 0; axis < 3; axis++) {
				int a = f[i + axis];
				int b = f[i + 3 + axis];
				int c = f[i + 6 + axis];
				int d = f[i + 9 + axis];
				assertEquals(a + c, b + d); // a rectangle
				low[axis] = Math.min(a, c);
				high[axis] = Math.max(a, c);
				int u = (axis + 1) % 3;
				int v = (axis + 2) % 3;
				normal[axis] = Integer.signum((f[i + 3 + u] - f[i + u]) * (f[i + 6 + v] - f[i + 3 + v])
						- (f[i + 3 + v] - f[i + v]) * (f[i + 6 + u] - f[i + 3 + u]));
			}
			int flat = normal[0] != 0 ? 0 : normal[1] != 0 ? 1 : 2;
			assertEquals(low[flat], high[flat]);
			int dir = switch (flat) {
				case 0 -> normal[0] < 0 ? HighlightGeometry.WEST : HighlightGeometry.EAST;
				case 1 -> normal[1] < 0 ? HighlightGeometry.DOWN : HighlightGeometry.UP;
				default -> normal[2] < 0 ? HighlightGeometry.NORTH : HighlightGeometry.SOUTH;
			};
			if (normal[flat] > 0) {
				low[flat]--; // the block is on the low side of its high face
			} else {
				high[flat]++;
			}
			for (int x = low[0]; x < high[0]; x++) {
				for (int y = low[1]; y < high[1]; y++) {
					for (int z = low[2]; z < high[2]; z++) {
						assertTrue(set.add(x + "," + y + "," + z + "," + dir));
					}
				}
			}
		}
		return set;
	}

	/** The faces between a block and no block, worked out one by one. */
	private static Set<String> expectedFaces(LongOpenHashSet chunk, LongOpenHashSet all) {
		int[][] offsets = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
		Set<String> set = new HashSet<>();
		for (long pos : chunk) {
			int x = BlockPos.getX(pos);
			int y = BlockPos.getY(pos);
			int z = BlockPos.getZ(pos);
			for (int dir = 0; dir < 6; dir++) {
				if (!all.contains(BlockPos.asLong(x + offsets[dir][0], y + offsets[dir][1], z + offsets[dir][2]))) {
					set.add(x + "," + y + "," + z + "," + dir);
				}
			}
		}
		return set;
	}

	/** Adds the unit edges ("x,y,z,axis") the lines cover. No edge is covered twice. */
	private static void addEdges(HighlightGeometry.Mesh mesh, Set<String> set) {
		int[] l = mesh.lines();
		for (int i = 0; i < l.length; i += HighlightGeometry.LINE_STRIDE) {
			int axis = l[i + 3] != l[i] ? 0 : l[i + 4] != l[i + 1] ? 1 : 2;
			for (int at = l[i + axis]; at < l[i + 3 + axis]; at++) {
				int[] edge = {l[i], l[i + 1], l[i + 2]};
				edge[axis] = at;
				assertTrue(set.add(edge[0] + "," + edge[1] + "," + edge[2] + "," + axis));
			}
		}
	}

	/** The edges where the surface of the solids turns, worked out one by one from the four cells around each. */
	private static Set<String> expectedEdges(LongOpenHashSet all) {
		Set<String> set = new HashSet<>();
		for (long pos : all) {
			for (int axis = 0; axis < 3; axis++) {
				int u = axis == 0 ? 1 : 0;
				int v = axis == 2 ? 1 : 2;
				for (int side = 0; side < 4; side++) {
					int[] edge = {BlockPos.getX(pos), BlockPos.getY(pos), BlockPos.getZ(pos)};
					edge[u] += side & 1;
					edge[v] += side >> 1;
					boolean[] cell = new boolean[4];
					int count = 0;
					for (int i = 0; i < 4; i++) {
						int[] at = edge.clone();
						at[u] -= i & 1;
						at[v] -= i >> 1;
						cell[i] = all.contains(BlockPos.asLong(at[0], at[1], at[2]));
						count += cell[i] ? 1 : 0;
					}
					if (count == 1 || count == 3 || count == 2 && cell[0] == cell[3]) {
						set.add(edge[0] + "," + edge[1] + "," + edge[2] + "," + axis);
					}
				}
			}
		}
		return set;
	}

	@Test
	void emptyInputGivesEmptyMesh() {
		assertTrue(build(new LongOpenHashSet()).isEmpty());
	}

	@Test
	void singleBlockHasSixFacesAndTwelveEdges() {
		HighlightGeometry.Mesh mesh = build(blocks(3, 64, 5));
		assertEquals(6, mesh.faceCount());
		assertEquals(12, mesh.lineCount());
		assertEquals(12, lineLength(mesh));
	}

	@Test
	void twoAdjacentBlocksDropTheSharedFaceAndJoinEdges() {
		HighlightGeometry.Mesh mesh = build(blocks(0, 64, 0, 1, 64, 0));
		assertEquals(6, mesh.faceCount());
		assertEquals(10, faceSet(mesh).size());
		// A 2x1x1 box: four lines of length 2 and eight of length 1; the flat edges
		// across the middle are not drawn.
		assertEquals(12, mesh.lineCount());
		assertEquals(4 * 2 + 8 * 1, lineLength(mesh));
	}

	@Test
	void twoByTwoByTwoIsOneCube() {
		LongOpenHashSet all = new LongOpenHashSet();
		for (int x = 0; x < 2; x++) {
			for (int y = 64; y < 66; y++) {
				for (int z = 0; z < 2; z++) {
					all.add(BlockPos.asLong(x, y, z));
				}
			}
		}
		HighlightGeometry.Mesh mesh = build(all);
		assertEquals(6, mesh.faceCount());
		assertEquals(24, faceSet(mesh).size()); // 6 sides of 2x2 unit faces
		assertEquals(12, mesh.lineCount()); // just the cube outline
		assertEquals(12 * 2, lineLength(mesh));
	}

	@Test
	void flatFloorKeepsOnlyItsOutline() {
		LongOpenHashSet all = new LongOpenHashSet();
		for (int x = 0; x < 4; x++) {
			for (int z = 0; z < 4; z++) {
				all.add(BlockPos.asLong(x, 64, z));
			}
		}
		HighlightGeometry.Mesh mesh = build(all);
		assertEquals(6, mesh.faceCount());
		assertEquals(16 + 16 + 16, faceSet(mesh).size());
		assertEquals(12, mesh.lineCount());
	}

	@Test
	void blocksTouchingOnlyAtACornerAreSeparateSolids() {
		HighlightGeometry.Mesh mesh = build(blocks(0, 64, 0, 1, 65, 1));
		assertEquals(12, mesh.faceCount());
		assertEquals(24, lineLength(mesh));
	}

	@Test
	void blocksTouchingOnlyAlongAnEdgeShareThatEdge() {
		HighlightGeometry.Mesh mesh = build(blocks(0, 64, 0, 1, 65, 0));
		assertEquals(12, mesh.faceCount());
		// Two cubes, 24 unit edges, one of them shared and emitted once.
		assertEquals(23, lineLength(mesh));
	}

	@Test
	void lShapeKeepsTheConcaveCornerEdge() {
		HighlightGeometry.Mesh mesh = build(blocks(0, 64, 0, 1, 64, 0, 0, 64, 1));
		assertEquals(3 * 6 - 4, faceSet(mesh).size());
		assertEquals(2 * 2 + 6, mesh.faceCount()); // top and bottom in two parts each
		// L prism: the 8-long outline on top and on the bottom, and 6 vertical corners (the
		// concave one included).
		assertEquals(2 * 8 + 6, lineLength(mesh));
	}

	@Test
	void chunkMeshesTogetherMatchTheWholeAcrossAChunkBorder() {
		LongOpenHashSet all = new LongOpenHashSet();
		for (int x = 14; x < 18; x++) {
			for (int y = 64; y < 66; y++) {
				for (int z = 14; z < 18; z++) {
					all.add(BlockPos.asLong(x, y, z));
				}
			}
		}
		int length = 0;
		Set<String> faceSet = new HashSet<>();
		for (int cx = 0; cx < 2; cx++) {
			for (int cz = 0; cz < 2; cz++) {
				HighlightGeometry.Mesh part = HighlightGeometry.build(chunkOf(all, cx, cz), all);
				length += lineLength(part);
				for (String face : faceSet(part)) {
					assertTrue(faceSet.add(face));
				}
			}
		}
		assertEquals(expectedFaces(all, all), faceSet);
		assertEquals(64, faceSet.size());
		// Edges are emitted once overall; only runs are cut at the chunk border.
		assertEquals(16 + 16 + 4 * 2, length);
	}

	@Test
	void removingABlockAndRebuildingReflectsTheChange() {
		LongOpenHashSet all = blocks(0, 64, 0, 1, 64, 0);
		assertEquals(10, faceSet(build(all)).size());
		all.remove(BlockPos.asLong(1, 64, 0));
		HighlightGeometry.Mesh mesh = build(all);
		assertEquals(6, mesh.faceCount());
		assertEquals(12, mesh.lineCount());
	}

	@Test
	void chunkWithNoBlocksOfItsOwnBuildsNothing() {
		LongOpenHashSet all = blocks(0, 64, 0);
		assertTrue(HighlightGeometry.build(chunkOf(all, 1, 0), all).isEmpty());
	}

	@Test
	void boundsAreTheOuterCornersOfTheChunksOwnBlocks() {
		LongOpenHashSet all = blocks(-3, -64, -20, -9, 100, -17, 0, 200, -20);
		HighlightGeometry.Mesh mesh = HighlightGeometry.build(chunkOf(all, -1, -2), all);
		assertEquals(-9, mesh.minX());
		assertEquals(-64, mesh.minY());
		assertEquals(-20, mesh.minZ());
		assertEquals(-2, mesh.maxX());
		assertEquals(101, mesh.maxY());
		assertEquals(-16, mesh.maxZ());
	}

	@Test
	void randomBlocksAcrossChunksGiveExactlyTheSurface() {
		Random random = new Random(42);
		// From scattered blocks to nearly solid ones, around the corner of four chunks at negative and positive coordinates.
		for (int percent : new int[] {5, 30, 50, 70, 95}) {
			LongOpenHashSet all = new LongOpenHashSet();
			for (int x = -18; x < 18; x++) {
				for (int z = -18; z < 18; z++) {
					for (int y = -64; y < -58; y++) {
						if (random.nextInt(100) < percent) {
							all.add(BlockPos.asLong(x, y, z));
						}
					}
				}
			}
			Set<String> edges = new HashSet<>();
			for (int cx = -2; cx < 2; cx++) {
				for (int cz = -2; cz < 2; cz++) {
					LongOpenHashSet chunk = chunkOf(all, cx, cz);
					HighlightGeometry.Mesh mesh = HighlightGeometry.build(chunk, all);
					assertEquals(expectedFaces(chunk, all), faceSet(mesh));
					addEdges(mesh, edges);
				}
			}
			assertEquals(expectedEdges(all), edges);
		}
	}
}
