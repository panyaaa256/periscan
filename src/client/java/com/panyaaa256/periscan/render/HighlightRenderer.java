package com.panyaaa256.periscan.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.scan.ChunkIndexedPositions;
import com.panyaaa256.periscan.scan.ScanManager;
import com.panyaaa256.periscan.scan.ScanResults;
import com.panyaaa256.periscan.scan.ZoneScanner;
import com.panyaaa256.periscan.zone.Zone;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongIterator;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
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
	// Time a frame may spend rebuilding meshes. Usually a few chunks changed and all are
	// rebuilt at once; the results of a large scan spread over frames instead of freezing one.
	private static final long MESH_BUDGET_NANOS = 3_000_000L;
	// How far outside the frustum a box still counts as in view: blocks, and a share of its
	// distance. The frustum leaves out view bobbing, which turns the view by up to half a degree.
	private static final double CULL_MARGIN = 2.0;
	private static final double CULL_MARGIN_PER_BLOCK = 0.02;

	/** Picks what is drawn of a chunk's mesh: its faces or its lines, as corners (x, y, z). */
	@FunctionalInterface
	private interface MeshPart {
		int[] corners(HighlightGeometry.Mesh mesh);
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

	// Unscanned chunks (ChunkPos longs) in view this frame.
	private static final LongArrayList PENDING_IN_VIEW = new LongArrayList();

	// 1.21.x hands the frame's frustum to the extraction event, before the one that draws.
	//? if <26.1
	//private static Frustum extractedFrustum;

	private HighlightRenderer() {
	}

	public static void init() {
		HighlightRenderTypes.init();
		//? if >=26.1 {
		LevelRenderEvents.COLLECT_SUBMITS.register(HighlightRenderer::render);
		//?} else {
		/*LevelRenderEvents.END_EXTRACTION.register(context -> extractedFrustum = context.frustum());
		LevelRenderEvents.AFTER_ENTITIES.register(HighlightRenderer::render);
		*///?}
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
		//? if >=26.1 {
		Vec3 camera = context.levelState().cameraRenderState.pos;
		Frustum frustum = context.levelState().cameraRenderState.cullFrustum;
		//?} else {
		/*Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().position();
		Frustum frustum = extractedFrustum;
		*///?}
		if (!select(level, config, camera, frustum)) {
			return; // nothing in view: no empty batches
		}
		//? if >=26.1 {
		PoseStack poseStack = context.poseStack();

		// One submit per render type: all fills in one batch, all lines in another. The lines
		// get a later order, as the game draws the batches of one order in no fixed order.
		context.submitNodeCollector().submitCustomGeometry(poseStack, HighlightRenderTypes.FILL_TYPE, (pose, fill) ->
				addSelected(new HighlightShapes.Output(fill, pose), camera, HighlightShapes::boxFaces, HighlightGeometry.Mesh::faces,
						FILL_ALPHA, PENDING_FILL_ALPHA));
		context.submitNodeCollector().order(1).submitCustomGeometry(poseStack, HighlightRenderTypes.LINE_TYPE, (pose, lines) ->
				addSelected(new HighlightShapes.Output(lines, pose), camera, HighlightShapes::boxEdges, HighlightGeometry.Mesh::lines,
						0xFF, 0xFF));
		//?} else {
		/*PoseStack.Pose pose = context.matrices().last();

		// All fills first, then all lines: BufferSource batches by RenderType and
		// ends the previous batch when a different type is requested.
		addSelected(new HighlightShapes.Output(context.consumers().getBuffer(HighlightRenderTypes.FILL_TYPE), pose), camera, HighlightShapes::boxFaces,
				HighlightGeometry.Mesh::faces, FILL_ALPHA, PENDING_FILL_ALPHA);
		addSelected(new HighlightShapes.Output(context.consumers().getBuffer(HighlightRenderTypes.LINE_TYPE), pose), camera, HighlightShapes::boxEdges,
				HighlightGeometry.Mesh::lines, 0xFF, 0xFF);
		*///?}
	}

	/**
	 * Rebuilds the meshes of the chunks that changed, as far as the frame has
	 * time; called once per frame before anything is drawn.
	 */
	private static void updateMeshes() {
		ScanResults results = ScanManager.INSTANCE.results();
		long deadline = System.nanoTime() + MESH_BUDGET_NANOS;
		for (Zone zone : Zone.VALUES) {
			ZONE_MESHES[zone.ordinal()].update(results.zone(zone), deadline);
		}
		FALLING_X_MESHES.update(results.fallingAlongX(), deadline);
		FALLING_Z_MESHES.update(results.fallingAlongZ(), deadline);
		OBSIDIAN_RISK_MESHES.update(results.obsidianRisk(), deadline);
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

	/**
	 * Picks what is drawn this frame, once for both the fills and the lines: the
	 * chunks in view, of the groups that are shown. Returns whether there is anything.
	 */
	private static boolean select(ClientLevel level, PeriScanConfig config, Vec3 camera, Frustum frustum) {
		boolean loadedChunksOnly = config.loadedChunksOnly;
		// The unscanned chunk boxes are drawn whether the chunk is loaded or not.
		HighlightMeshes.Filter filter = (key, mesh) -> (!loadedChunksOnly || level.getChunkSource().hasChunk(
				ChunkIndexedPositions.chunkX(key), ChunkIndexedPositions.chunkZ(key)))
				&& inView(frustum, camera, mesh.minX(), mesh.minY(), mesh.minZ(), mesh.maxX(), mesh.maxY(), mesh.maxZ());
		boolean any = false;
		for (Zone zone : Zone.VALUES) {
			if (config.zone(zone).visible) {
				any |= ZONE_MESHES[zone.ordinal()].select(filter);
			}
		}
		if (config.trenchInner.visible) {
			any |= FALLING_X_MESHES.select(filter);
			any |= FALLING_Z_MESHES.select(filter);
		}
		if (config.obsidianRisk.visible) {
			any |= OBSIDIAN_RISK_MESHES.select(filter);
		}
		if (config.showPendingChunks) {
			any |= selectPendingChunks(level, camera, frustum);
		}
		return any;
	}

	/** Whether the box (world coordinates) may be on screen. */
	private static boolean inView(Frustum frustum, Vec3 camera, double minX, double minY, double minZ,
			double maxX, double maxY, double maxZ) {
		if (frustum == null) {
			return true;
		}
		double distance = Math.abs((minX + maxX) / 2 - camera.x) + Math.abs((minY + maxY) / 2 - camera.y)
				+ Math.abs((minZ + maxZ) / 2 - camera.z);
		double margin = CULL_MARGIN + distance * CULL_MARGIN_PER_BLOCK;
		return frustum.isVisible(new AABB(minX - margin, minY - margin, minZ - margin,
				maxX + margin, maxY + margin, maxZ + margin));
	}

	/** Emits what {@link #select} picked: the faces or the lines. */
	private static void addSelected(HighlightShapes.Output out, Vec3 camera, HighlightShapes.BoxDrawer boxDrawer, MeshPart part, int alpha,
			int pendingAlpha) {
		PeriScanConfig config = PeriScanConfig.get();
		for (Zone zone : Zone.VALUES) {
			if (config.zone(zone).visible) {
				addMeshes(out, camera, part, ZONE_MESHES[zone.ordinal()], argb(alpha, config.zone(zone).color));
			}
		}
		// Falling-block runs belong to the trench inner zone: they use its color and are hidden with it.
		if (config.trenchInner.visible) {
			int fallingColor = argb(alpha, config.trenchInner.color);
			addMeshes(out, camera, part, FALLING_X_MESHES, fallingColor);
			addMeshes(out, camera, part, FALLING_Z_MESHES, fallingColor);
		}
		if (config.obsidianRisk.visible) {
			addMeshes(out, camera, part, OBSIDIAN_RISK_MESHES, argb(alpha, config.obsidianRisk.color));
		}
		if (config.showPendingChunks) {
			addPendingChunkBoxes(out, camera, boxDrawer, argb(pendingAlpha, config.pendingChunkColor));
		}
	}

	private static int argb(int alpha, Color color) {
		return (alpha << 24) | (color.getRGB() & 0xFFFFFF);
	}

	/** Streams the selected meshes into the buffer, converting to camera-relative coordinates. */
	private static void addMeshes(HighlightShapes.Output out, Vec3 camera, MeshPart part, HighlightMeshes meshes, int color) {
		for (HighlightGeometry.Mesh mesh : meshes.selected()) {
			HighlightShapes.meshCorners(out, camera, color, part.corners(mesh));
		}
	}

	/** Picks the unscanned chunks near the camera and in view. Returns whether there are any. */
	private static boolean selectPendingChunks(ClientLevel level, Vec3 camera, Frustum frustum) {
		PENDING_IN_VIEW.clear();
		ZoneScanner scanner = ScanManager.INSTANCE.scanner();
		if (scanner == null) {
			return false;
		}
		int minY = scanner.minY(level);
		int maxY = scanner.maxY(level) + 1;
		if (maxY <= minY) {
			return false;
		}
		LongIterator it = ScanManager.INSTANCE.results().pendingChunks().iterator();
		while (it.hasNext()) {
			long key = it.nextLong();
			double blockX = ChunkPos.getX(key) * 16.0;
			double blockZ = ChunkPos.getZ(key) * 16.0;
			double dx = blockX + 8 - camera.x;
			double dz = blockZ + 8 - camera.z;
			if (dx * dx + dz * dz <= PENDING_RENDER_DISTANCE * PENDING_RENDER_DISTANCE
					&& inView(frustum, camera, blockX, minY, blockZ, blockX + 16, maxY, blockZ + 16)) {
				PENDING_IN_VIEW.add(key);
			}
		}
		return !PENDING_IN_VIEW.isEmpty();
	}

	/** Draws one box over each selected unscanned chunk, spanning the scan's Y range. */
	private static void addPendingChunkBoxes(HighlightShapes.Output out, Vec3 camera, HighlightShapes.BoxDrawer drawer, int color) {
		ClientLevel level = Minecraft.getInstance().level;
		ZoneScanner scanner = ScanManager.INSTANCE.scanner();
		if (level == null || scanner == null) {
			return;
		}
		float y0 = (float) (scanner.minY(level) - camera.y);
		float y1 = (float) (scanner.maxY(level) + 1 - camera.y);
		for (int i = 0; i < PENDING_IN_VIEW.size(); i++) {
			long key = PENDING_IN_VIEW.getLong(i);
			float x0 = (float) (ChunkPos.getX(key) * 16.0 - camera.x);
			float z0 = (float) (ChunkPos.getZ(key) * 16.0 - camera.z);
			drawer.draw(out, color, x0, y0, z0, x0 + 16, y1, z0 + 16);
		}
	}
}
