package com.panyaaa256.periscan.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.integration.iris.IrisIntegration;
import com.panyaaa256.periscan.scan.ChunkIndexedPositions;
import com.panyaaa256.periscan.scan.ScanManager;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.zone.Zone;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;

/**
 * Draws highlighted blocks as translucent filled boxes with outlines, visible
 * through terrain (depth test always passes).
 */
public final class HighlightRenderer {
	private static final int FILL_ALPHA = 0x40;
	private static final int PENDING_FILL_ALPHA = 0x18;
	// Pending chunk boxes are only drawn within this horizontal distance of the camera.
	private static final double PENDING_RENDER_DISTANCE = 2048.0;

	private static final RenderPipeline FILL_PIPELINE = pipeline("pipeline/highlight_fill", false);
	private static final RenderPipeline LINE_PIPELINE = pipeline("pipeline/highlight_lines", true);

	private static final RenderType FILL_TYPE = renderType("periscan_highlight_fill", FILL_PIPELINE);
	private static final RenderType LINE_TYPE = renderType("periscan_highlight_lines", LINE_PIPELINE);

	/** Emits one axis-aligned box (camera-relative coordinates) as faces or edges. */
	@FunctionalInterface
	private interface BoxDrawer {
		void draw(VertexConsumer buffer, PoseStack.Pose pose, int color,
				float x0, float y0, float z0, float x1, float y1, float z1);
	}

	/** Emits the cached faces or lines of one chunk, given the camera position. */
	@FunctionalInterface
	private interface MeshDrawer {
		void draw(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, int color, HighlightGeometry.Mesh mesh);
	}

	// Cached shapes per highlight group, indexed by Zone ordinal; colour is applied at draw time.
	private static final HighlightMeshes[] ZONE_MESHES = new HighlightMeshes[Zone.VALUES.length];
	private static final HighlightMeshes FALLING_X_MESHES = new HighlightMeshes();
	private static final HighlightMeshes FALLING_Z_MESHES = new HighlightMeshes();
	private static final HighlightMeshes OBSIDIAN_RISK_MESHES = new HighlightMeshes();

	static {
		for (int i = 0; i < ZONE_MESHES.length; i++) {
			ZONE_MESHES[i] = new HighlightMeshes();
		}
	}

	private HighlightRenderer() {
	}

	/**
	 * Translucent position+color pipeline that draws through terrain. The
	 * position_color shader applies no fog, so highlights beyond the render
	 * distance keep their color (vanilla's line shader would fade them to fog).
	 */
	private static RenderPipeline pipeline(String path, boolean lines) {
		RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
				.withLocation(PeriScan.id(path))
				.withVertexShader("core/position_color")
				.withFragmentShader("core/position_color")
				.withCull(false);
		// 26.1 grouped blending and depth settings into target/stencil states.
		//? if >=26.1 {
		builder.withColorTargetState(new com.mojang.renderpearl.api.pipeline.ColorTargetState(BlendFunction.TRANSLUCENT))
				.withDepthStencilState(new com.mojang.renderpearl.api.pipeline.DepthStencilState(
						com.mojang.renderpearl.api.pipeline.CompareOp.ALWAYS_PASS, false));
		//?} else {
		/*builder.withBlend(BlendFunction.TRANSLUCENT)
				.withDepthTestFunction(com.mojang.blaze3d.platform.DepthTestFunction.NO_DEPTH_TEST)
				.withDepthWrite(false);
		*///?}
		// 26.2 split the vertex format into a vertex binding and a primitive topology.
		//? if >=26.2 {
		builder.withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
				.withPrimitiveTopology(lines
						? com.mojang.renderpearl.api.pipeline.PrimitiveTopology.DEBUG_LINES
						: com.mojang.renderpearl.api.pipeline.PrimitiveTopology.QUADS);
		//?} else {
		/*builder.withVertexFormat(DefaultVertexFormat.POSITION_COLOR, lines
				? com.mojang.blaze3d.vertex.VertexFormat.Mode.DEBUG_LINES
				: com.mojang.blaze3d.vertex.VertexFormat.Mode.QUADS);
		*///?}
		return RenderPipelines.register(builder.build());
	}

	private static RenderType renderType(String name, RenderPipeline pipeline) {
		// 1.21.11 replaced RenderType's composite state with RenderSetup. On
		// 1.21.x the geometry goes through a shared BufferSource, whose default
		// buffer is too small for large scans.
		//? if >=26.1 {
		return RenderType.create(name, net.minecraft.client.renderer.rendertype.RenderSetup.builder(pipeline)
				.createRenderSetup());
		//?} elif >=1.21.11 {
		/*return RenderType.create(name, net.minecraft.client.renderer.rendertype.RenderSetup.builder(pipeline)
				.bufferSize(1 << 20).createRenderSetup());
		*///?} else {
		/*return RenderType.create(name, 1 << 20, pipeline, RenderType.CompositeState.builder().createCompositeState(false));
		*///?}
	}

	public static void init() {
		// Iris only draws pipelines it can map to a shader-pack program; without
		// this the highlights are invisible whenever a shader pack is active.
		IrisIntegration.assignBasicPipeline(FILL_PIPELINE);
		IrisIntegration.assignBasicPipeline(LINE_PIPELINE);
		//? if >=26.1 {
		LevelRenderEvents.COLLECT_SUBMITS.register(HighlightRenderer::render);
		//?} else
		//LevelRenderEvents.AFTER_ENTITIES.register(HighlightRenderer::render);
	}

	private static void render(LevelRenderContext context) {
		ScanManager scan = ScanManager.INSTANCE;
		if (!scan.isActive()) {
			releaseMeshes();
			return;
		}
		// Highlights only exist in the dimension the region was started in.
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null || level.dimension() != scan.dimension()) {
			releaseMeshes();
			return;
		}
		updateMeshes();
		// Hidden by the user: the meshes are still kept up to date above, so showing
		// the highlights again needs no rebuild.
		PeriScanConfig config = PeriScanConfig.get();
		if (!config.showHighlights) {
			return;
		}
		LongPredicate chunks = chunkFilter(level, config.loadedChunksOnly);
		//? if >=26.1 {
		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack poseStack = context.poseStack();

		// One submit per render type: all fills in one batch, all lines in another.
		context.submitNodeCollector().submitCustomGeometry(poseStack, FILL_TYPE, (pose, fill) ->
				addAllBoxes(fill, pose, camera, chunks, HighlightRenderer::boxFaces, HighlightRenderer::meshFaces,
						FILL_ALPHA, PENDING_FILL_ALPHA));
		context.submitNodeCollector().submitCustomGeometry(poseStack, LINE_TYPE, (pose, lines) ->
				addAllBoxes(lines, pose, camera, chunks, HighlightRenderer::boxEdges, HighlightRenderer::meshLines,
						0xFF, 0xFF));
		//?} else {
		/*Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		PoseStack.Pose pose = context.matrices().last();

		// All fills first, then all lines: BufferSource batches by RenderType and
		// ends the previous batch when a different type is requested.
		addAllBoxes(context.consumers().getBuffer(FILL_TYPE), pose, camera, chunks, HighlightRenderer::boxFaces,
				HighlightRenderer::meshFaces, FILL_ALPHA, PENDING_FILL_ALPHA);
		addAllBoxes(context.consumers().getBuffer(LINE_TYPE), pose, camera, chunks, HighlightRenderer::boxEdges,
				HighlightRenderer::meshLines, 0xFF, 0xFF);
		*///?}
	}

	/** Rebuilds the meshes of the chunks that changed; called once per frame before anything is drawn. */
	private static void updateMeshes() {
		ScanManager scan = ScanManager.INSTANCE;
		for (Zone zone : Zone.VALUES) {
			ZONE_MESHES[zone.ordinal()].update(scan.highlightIndex(zone));
		}
		FALLING_X_MESHES.update(scan.fallingAlongXIndex());
		FALLING_Z_MESHES.update(scan.fallingAlongZIndex());
		OBSIDIAN_RISK_MESHES.update(scan.obsidianRiskIndex());
	}

	/** Drops the cached meshes while nothing is drawn, so they do not outlive the scan. */
	private static void releaseMeshes() {
		for (HighlightMeshes meshes : ZONE_MESHES) {
			meshes.release();
		}
		FALLING_X_MESHES.release();
		FALLING_Z_MESHES.release();
		OBSIDIAN_RISK_MESHES.release();
	}

	private static void addAllBoxes(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, LongPredicate chunks,
			BoxDrawer drawer, MeshDrawer meshDrawer, int alpha, int pendingAlpha) {
		PeriScanConfig config = PeriScanConfig.get();
		for (Zone zone : Zone.VALUES) {
			if (config.zone(zone).visible) {
				addMeshes(buffer, pose, camera, meshDrawer, ZONE_MESHES[zone.ordinal()], chunks,
						argb(alpha, config.zone(zone).color));
			}
		}
		// Falling-block runs belong to the trench inner zone: they use its color and are hidden with it.
		if (config.trenchInner.visible) {
			int fallingColor = argb(alpha, config.trenchInner.color);
			addMeshes(buffer, pose, camera, meshDrawer, FALLING_X_MESHES, chunks, fallingColor);
			addMeshes(buffer, pose, camera, meshDrawer, FALLING_Z_MESHES, chunks, fallingColor);
		}
		if (config.obsidianRisk.visible) {
			addMeshes(buffer, pose, camera, meshDrawer, OBSIDIAN_RISK_MESHES, chunks,
					argb(alpha, config.obsidianRisk.color));
		}
		if (config.showPendingChunks) {
			addPendingChunkBoxes(buffer, pose, camera, drawer, argb(pendingAlpha, config.pendingChunkColor));
		}
	}

	/**
	 * The chunks whose block highlights are drawn: every chunk, or only those this
	 * client has loaded. The unscanned chunk boxes are not filtered.
	 */
	private static LongPredicate chunkFilter(ClientLevel level, boolean loadedChunksOnly) {
		if (!loadedChunksOnly) {
			return key -> true;
		}
		return key -> level.getChunkSource().hasChunk(
				ChunkIndexedPositions.chunkX(key), ChunkIndexedPositions.chunkZ(key));
	}

	private static int argb(int alpha, Color color) {
		return (alpha << 24) | (color.getRGB() & 0xFFFFFF);
	}

	/** Streams the cached meshes into the buffer, converting to camera-relative coordinates. */
	private static void addMeshes(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, MeshDrawer drawer,
			HighlightMeshes meshes, LongPredicate chunks, int color) {
		meshes.forEach(chunks, mesh -> drawer.draw(buffer, pose, camera, color, mesh));
	}

	private static void meshFaces(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, int color,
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

	private static void meshLines(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, int color,
			HighlightGeometry.Mesh mesh) {
		int[] lines = mesh.lines();
		for (int i = 0; i < lines.length; i += HighlightGeometry.LINE_STRIDE) {
			line(buffer, pose, color,
					(float) (lines[i] - camera.x), (float) (lines[i + 1] - camera.y), (float) (lines[i + 2] - camera.z),
					(float) (lines[i + 3] - camera.x), (float) (lines[i + 4] - camera.y), (float) (lines[i + 5] - camera.z));
		}
	}

	/** Draws one box over each unscanned chunk near the camera, spanning the scan's Y range. */
	private static void addPendingChunkBoxes(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera,
			BoxDrawer drawer, int color) {
		ClientLevel level = Minecraft.getInstance().level;
		ZoneScanner scanner = ScanManager.INSTANCE.scanner();
		if (level == null || scanner == null) {
			return;
		}
		float y0 = (float) (scanner.minY(level) - camera.y);
		float y1 = (float) (scanner.maxY(level) + 1 - camera.y);
		if (y1 <= y0) {
			return;
		}
		LongIterator it = ScanManager.INSTANCE.pendingChunks().iterator();
		while (it.hasNext()) {
			long key = it.nextLong();
			double blockX = ChunkPos.getX(key) * 16.0;
			double blockZ = ChunkPos.getZ(key) * 16.0;
			double dx = blockX + 8 - camera.x;
			double dz = blockZ + 8 - camera.z;
			if (dx * dx + dz * dz > PENDING_RENDER_DISTANCE * PENDING_RENDER_DISTANCE) {
				continue;
			}
			float x0 = (float) (blockX - camera.x);
			float z0 = (float) (blockZ - camera.z);
			drawer.draw(buffer, pose, color, x0, y0, z0, x0 + 16, y1, z0 + 16);
		}
	}

	private static void boxFaces(VertexConsumer buffer, PoseStack.Pose pose, int color,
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

	private static void boxEdges(VertexConsumer buffer, PoseStack.Pose pose, int color,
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
