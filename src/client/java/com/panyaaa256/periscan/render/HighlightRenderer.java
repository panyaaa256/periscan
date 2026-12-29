package com.panyaaa256.periscan.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.scan.ChunkIndexedPositions;
import com.panyaaa256.periscan.scan.ScanManager;
import com.panyaaa256.periscan.scan.ScanResults;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.zone.Zone;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongPredicate;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

import java.awt.Color;

/**
 * Draws what the scan has found: decides what is drawn, and in which color, and
 * keeps the meshes up to date. How it looks is in {@link HighlightRenderTypes}
 * and {@link HighlightShapes}.
 */
public final class HighlightRenderer {
	private static final int FILL_ALPHA = 0x40;
	private static final int PENDING_FILL_ALPHA = 0x18;
	// Pending chunk boxes are only drawn within this horizontal distance of the camera.
	private static final double PENDING_RENDER_DISTANCE = 2048.0;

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

	public static void init() {
		HighlightRenderTypes.init();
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
		context.submitNodeCollector().submitCustomGeometry(poseStack, HighlightRenderTypes.FILL_TYPE, (pose, fill) ->
				addAllBoxes(fill, pose, camera, chunks, HighlightShapes::boxFaces, HighlightShapes::meshFaces,
						FILL_ALPHA, PENDING_FILL_ALPHA));
		context.submitNodeCollector().submitCustomGeometry(poseStack, HighlightRenderTypes.LINE_TYPE, (pose, lines) ->
				addAllBoxes(lines, pose, camera, chunks, HighlightShapes::boxEdges, HighlightShapes::meshLines,
						0xFF, 0xFF));
		//?} else {
		/*Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		PoseStack.Pose pose = context.matrices().last();

		// All fills first, then all lines: BufferSource batches by RenderType and
		// ends the previous batch when a different type is requested.
		addAllBoxes(context.consumers().getBuffer(HighlightRenderTypes.FILL_TYPE), pose, camera, chunks, HighlightShapes::boxFaces,
				HighlightShapes::meshFaces, FILL_ALPHA, PENDING_FILL_ALPHA);
		addAllBoxes(context.consumers().getBuffer(HighlightRenderTypes.LINE_TYPE), pose, camera, chunks, HighlightShapes::boxEdges,
				HighlightShapes::meshLines, 0xFF, 0xFF);
		*///?}
	}

	/** Rebuilds the meshes of the chunks that changed; called once per frame before anything is drawn. */
	private static void updateMeshes() {
		ScanResults results = ScanManager.INSTANCE.results();
		for (Zone zone : Zone.VALUES) {
			ZONE_MESHES[zone.ordinal()].update(results.zone(zone));
		}
		FALLING_X_MESHES.update(results.fallingAlongX());
		FALLING_Z_MESHES.update(results.fallingAlongZ());
		OBSIDIAN_RISK_MESHES.update(results.obsidianRisk());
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
			HighlightShapes.BoxDrawer drawer, HighlightShapes.MeshDrawer meshDrawer, int alpha, int pendingAlpha) {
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
	private static void addMeshes(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera, HighlightShapes.MeshDrawer drawer,
			HighlightMeshes meshes, LongPredicate chunks, int color) {
		meshes.forEach(chunks, mesh -> drawer.draw(buffer, pose, camera, color, mesh));
	}

	/** Draws one box over each unscanned chunk near the camera, spanning the scan's Y range. */
	private static void addPendingChunkBoxes(VertexConsumer buffer, PoseStack.Pose pose, Vec3 camera,
			HighlightShapes.BoxDrawer drawer, int color) {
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
		LongIterator it = ScanManager.INSTANCE.results().pendingChunks().iterator();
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
}
