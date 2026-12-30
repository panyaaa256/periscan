package com.panyaaa256.periscan.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4fc;

/**
 * Emits the vertices of boxes and cached meshes, relative to the camera, in one
 * color: as faces or as lines, for the matching render type.
 */
final class HighlightShapes {
	/**
	 * Where the vertices of one batch go. The pose is almost always the identity,
	 * as the camera's rotation is in the model view matrix, so then the matrix
	 * is not applied to every vertex.
	 */
	record Output(VertexConsumer buffer, PoseStack.Pose pose, boolean identity) {
		Output(VertexConsumer buffer, PoseStack.Pose pose) {
			this(buffer, pose, (pose.pose().properties() & Matrix4fc.PROPERTY_IDENTITY) != 0);
		}

		void vertex(float x, float y, float z, int color) {
			(identity ? buffer.addVertex(x, y, z) : buffer.addVertex(pose, x, y, z)).setColor(color);
		}
	}

	/** Emits one axis-aligned box (camera-relative coordinates) as faces or edges. */
	@FunctionalInterface
	interface BoxDrawer {
		void draw(Output out, int color, float x0, float y0, float z0, float x1, float y1, float z1);
	}

	private HighlightShapes() {
	}

	/** Emits a cached mesh's faces or lines, given their corners (x, y, z in world coordinates). */
	static void meshCorners(Output out, Vec3 camera, int color, int[] corners) {
		double cameraX = camera.x;
		double cameraY = camera.y;
		double cameraZ = camera.z;
		for (int i = 0; i < corners.length; i += 3) {
			out.vertex((float) (corners[i] - cameraX), (float) (corners[i + 1] - cameraY),
					(float) (corners[i + 2] - cameraZ), color);
		}
	}

	static void boxFaces(Output out, int color,
			float x0, float y0, float z0, float x1, float y1, float z1) {
		quad(out, color, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1); // bottom
		quad(out, color, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0); // top
		quad(out, color, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0); // north (z0)
		quad(out, color, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1); // south (z1)
		quad(out, color, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0); // west (x0)
		quad(out, color, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1); // east (x1)
	}

	private static void quad(Output out, int color,
			float ax, float ay, float az, float bx, float by, float bz,
			float cx, float cy, float cz, float dx, float dy, float dz) {
		out.vertex(ax, ay, az, color);
		out.vertex(bx, by, bz, color);
		out.vertex(cx, cy, cz, color);
		out.vertex(dx, dy, dz, color);
	}

	static void boxEdges(Output out, int color,
			float x0, float y0, float z0, float x1, float y1, float z1) {
		// bottom rectangle
		line(out, color, x0, y0, z0, x1, y0, z0);
		line(out, color, x1, y0, z0, x1, y0, z1);
		line(out, color, x1, y0, z1, x0, y0, z1);
		line(out, color, x0, y0, z1, x0, y0, z0);
		// top rectangle
		line(out, color, x0, y1, z0, x1, y1, z0);
		line(out, color, x1, y1, z0, x1, y1, z1);
		line(out, color, x1, y1, z1, x0, y1, z1);
		line(out, color, x0, y1, z1, x0, y1, z0);
		// vertical edges
		line(out, color, x0, y0, z0, x0, y1, z0);
		line(out, color, x1, y0, z0, x1, y1, z0);
		line(out, color, x1, y0, z1, x1, y1, z1);
		line(out, color, x0, y0, z1, x0, y1, z1);
	}

	private static void line(Output out, int color,
			float ax, float ay, float az, float bx, float by, float bz) {
		out.vertex(ax, ay, az, color);
		out.vertex(bx, by, bz, color);
	}
}
