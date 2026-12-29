package com.panyaaa256.periscan.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;

/**
 * Emits the vertices of boxes and cached meshes, relative to the camera, in one
 * color: as faces or as lines, for the matching render type.
 */
final class HighlightShapes {
	/** Emits one axis-aligned box (camera-relative coordinates) as faces or edges. */
	@FunctionalInterface
	interface BoxDrawer {
		void draw(VertexConsumer buffer, PoseStack.Pose pose, int color,
				float x0, float y0, float z0, float x1, float y1, float z1);
	}

	/** Emits the cached faces or lines of one chunk, given the camera position. */
	@FunctionalInterface
	interface MeshDrawer {
		void draw(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, int color, HighlightGeometry.Mesh mesh);
	}

	private HighlightShapes() {
	}

	static void meshFaces(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, int color,
			HighlightGeometry.Mesh mesh) {
		int[] faces = mesh.faces();
		for (int i = 0; i < faces.length; i += HighlightGeometry.FACE_STRIDE) {
			float x0 = (float) (faces[i] - camera.x);
			float y0 = (float) (faces[i + 1] - camera.y);
			float z0 = (float) (faces[i + 2] - camera.z);
			float x1 = x0 + 1;
			float y1 = y0 + 1;
			float z1 = z0 + 1;
			switch (faces[i + 3]) {
				case HighlightGeometry.DOWN -> quad(buffer, pose, color, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
				case HighlightGeometry.UP -> quad(buffer, pose, color, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
				case HighlightGeometry.NORTH -> quad(buffer, pose, color, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0);
				case HighlightGeometry.SOUTH -> quad(buffer, pose, color, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
				case HighlightGeometry.WEST -> quad(buffer, pose, color, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
				default -> quad(buffer, pose, color, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1);
			}
		}
	}

	static void meshLines(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, int color,
			HighlightGeometry.Mesh mesh) {
		int[] lines = mesh.lines();
		for (int i = 0; i < lines.length; i += HighlightGeometry.LINE_STRIDE) {
			line(buffer, pose, color,
					(float) (lines[i] - camera.x), (float) (lines[i + 1] - camera.y), (float) (lines[i + 2] - camera.z),
					(float) (lines[i + 3] - camera.x), (float) (lines[i + 4] - camera.y), (float) (lines[i + 5] - camera.z));
		}
	}

	static void boxFaces(VertexConsumer buffer, PoseStack.Pose pose, int color,
			float x0, float y0, float z0, float x1, float y1, float z1) {
		quad(buffer, pose, color, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1); // bottom
		quad(buffer, pose, color, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0); // top
		quad(buffer, pose, color, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0); // north (z0)
		quad(buffer, pose, color, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1); // south (z1)
		quad(buffer, pose, color, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0); // west (x0)
		quad(buffer, pose, color, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1); // east (x1)
	}

	private static void quad(VertexConsumer buffer, PoseStack.Pose pose, int color,
			float ax, float ay, float az, float bx, float by, float bz,
			float cx, float cy, float cz, float dx, float dy, float dz) {
		buffer.addVertex(pose, ax, ay, az).setColor(color);
		buffer.addVertex(pose, bx, by, bz).setColor(color);
		buffer.addVertex(pose, cx, cy, cz).setColor(color);
		buffer.addVertex(pose, dx, dy, dz).setColor(color);
	}

	static void boxEdges(VertexConsumer buffer, PoseStack.Pose pose, int color,
			float x0, float y0, float z0, float x1, float y1, float z1) {
		// bottom rectangle
		line(buffer, pose, color, x0, y0, z0, x1, y0, z0);
		line(buffer, pose, color, x1, y0, z0, x1, y0, z1);
		line(buffer, pose, color, x1, y0, z1, x0, y0, z1);
		line(buffer, pose, color, x0, y0, z1, x0, y0, z0);
		// top rectangle
		line(buffer, pose, color, x0, y1, z0, x1, y1, z0);
		line(buffer, pose, color, x1, y1, z0, x1, y1, z1);
		line(buffer, pose, color, x1, y1, z1, x0, y1, z1);
		line(buffer, pose, color, x0, y1, z1, x0, y1, z0);
		// vertical edges
		line(buffer, pose, color, x0, y0, z0, x0, y1, z0);
		line(buffer, pose, color, x1, y0, z0, x1, y1, z0);
		line(buffer, pose, color, x1, y0, z1, x1, y1, z1);
		line(buffer, pose, color, x0, y0, z1, x0, y1, z1);
	}

	private static void line(VertexConsumer buffer, PoseStack.Pose pose, int color,
			float ax, float ay, float az, float bx, float by, float bz) {
		buffer.addVertex(pose, ax, ay, az).setColor(color);
		buffer.addVertex(pose, bx, by, bz).setColor(color);
	}
}
