package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.compat.VersionCompat;
import com.panyaaa256.periscan.config.PeriScanConfig;
import com.panyaaa256.periscan.network.BlockUpdatesPayload;
import com.panyaaa256.periscan.network.ChunkResultsPayload;
import com.panyaaa256.periscan.network.FallingRunsPayload;
import com.panyaaa256.periscan.network.ObsidianRiskErrorPayload;
import com.panyaaa256.periscan.network.ObsidianRiskPayload;
import com.panyaaa256.periscan.network.ObsidianRiskProgressPayload;
import com.panyaaa256.periscan.network.ScanChangePayload;
import com.panyaaa256.periscan.network.ScanChangedPayload;
import com.panyaaa256.periscan.network.ScanFinishedPayload;
import com.panyaaa256.periscan.network.ScanRefusedPayload;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.network.ScanStopPayload;
import com.panyaaa256.periscan.network.ServerPeriScan;
import com.panyaaa256.periscan.network.TranslatableMessage;
import com.panyaaa256.periscan.zone.Zone;
import com.panyaaa256.periscan.zone.ZoneLayout;
import com.panyaaa256.periscan.zone.ZoneMatcher;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ScanManager {
	public static final ScanManager INSTANCE = new ScanManager();

	// Ticks between the safety-net revalidations of the highlights (see onTick).
	private static final int VALIDATE_INTERVAL_TICKS = 20;
	private static final int ALL_ZONES = (1 << Zone.VALUES.length) - 1;

	// Remote mode: the server has PeriScan and scans the region itself, whether
	// this client has the chunks loaded or not, and sends the results.
	private boolean remote;
	// Number of the server's scan whose results are taken; results of older ones are dropped.
	private int scanId;
	// Number of the last scan request sent to the server. Above scanId while the
	// server has yet to answer a change of settings (see change): until it does,
	// the results of the scan before it are taken.
	private int requestedScanId;
	// The zones (Zone masks) the server's chunk results carry: every zone, or the
	// eater zone alone when the server went on with a change of settings.
	private int resultZones = ALL_ZONES;
	private ZoneScanner scanner;
	// The scanner's layout, kept at hand as almost every method needs it.
	private ZoneLayout layout;
	private ResourceKey<Level> dimension;
	private ChunkPos cornerA;
	private ChunkPos cornerB;
	private final EnumMap<Zone, ChunkIndexedPositions> highlights = new EnumMap<>(Zone.class);
	private final FallingRunTracker fallingRuns = new FallingRunTracker();
	// Lava sources the eater will turn to obsidian (remote mode only: the server works them out).
	private final ChunkIndexedPositions obsidianRisk = new ChunkIndexedPositions();
	// Whether the scan sent to the server (scanId) asked for the obsidian prediction.
	private boolean askedObsidianRisk;
	// Whether the server said it scans without the prediction as its config is wrong (ObsidianRiskErrorPayload).
	private boolean obsidianRiskError;
	// When the scan was sent to the server (System.nanoTime()), to tell how long it took.
	private long remoteStartNanos;
	// askedObsidianRisk and remoteStartNanos of the last change of settings, until the server answers it.
	private boolean changeAsksObsidianRisk;
	private long changeNanos;
	private final LongOpenHashSet pendingChunks = new LongOpenHashSet();
	// Positions (BlockPos longs) in the scanned zones whose block changed since the last tick.
	private final LongOpenHashSet changedBlocks = new LongOpenHashSet();
	private final ZoneScanner.Sink addHighlight = (zone, pos) -> highlights.get(zone).add(pos);
	private int tickCounter = 0;
	private boolean dormantNoticePending = false;

	private ScanManager() {
		for (Zone zone : Zone.VALUES) {
			highlights.put(zone, new ChunkIndexedPositions());
		}
	}

	public void init() {
		ClientChunkEvents.CHUNK_LOAD.register(this::onChunkLoad);
		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
		// The server ends the scan itself when the player leaves.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
		ClientPlayNetworking.registerGlobalReceiver(ChunkResultsPayload.TYPE, (payload, context) -> onChunkResults(payload));
		ClientPlayNetworking.registerGlobalReceiver(ScanFinishedPayload.TYPE, (payload, context) -> onScanFinished(payload));
		ClientPlayNetworking.registerGlobalReceiver(ScanChangedPayload.TYPE, (payload, context) -> onScanChanged(payload));
		ClientPlayNetworking.registerGlobalReceiver(ScanRefusedPayload.TYPE, (payload, context) -> onScanRefused(payload));
		ClientPlayNetworking.registerGlobalReceiver(ObsidianRiskErrorPayload.TYPE, (payload, context) -> onObsidianRiskError(payload));
		ClientPlayNetworking.registerGlobalReceiver(BlockUpdatesPayload.TYPE, (payload, context) -> onBlockUpdates(payload));
		ClientPlayNetworking.registerGlobalReceiver(FallingRunsPayload.TYPE, (payload, context) -> onFallingRuns(payload));
		ClientPlayNetworking.registerGlobalReceiver(ObsidianRiskPayload.TYPE, (payload, context) -> onObsidianRisk(payload));
		ClientPlayNetworking.registerGlobalReceiver(ObsidianRiskProgressPayload.TYPE, (payload, context) -> onObsidianRiskProgress(payload));
	}

	public boolean isActive() {
		return layout != null;
	}

	/** Dimension the region belongs to; scanning, validation and rendering only happen there. */
	public ResourceKey<Level> dimension() {
		return dimension;
	}

	/**
	 * Shows the "saved profile available, run /peri scan reload" chat notice on the
	 * next tick. Used when a saved region is found on login; nothing is scanned
	 * until the user actually reloads.
	 */
	public void showDormantNotice() {
		this.dormantNoticePending = true;
	}

	/**
	 * Highlighted blocks of the zone (BlockPos longs), with the per-chunk index
	 * and change record the renderer uses. Do not modify.
	 */
	public ChunkIndexedPositions highlightIndex(Zone zone) {
		return highlights.get(zone);
	}

	/** Falling-block run highlights with runs along the X axis. Do not modify. */
	public ChunkIndexedPositions fallingAlongXIndex() {
		return fallingRuns.alongXIndex();
	}

	/** Falling-block run highlights with runs along the Z axis. Do not modify. */
	public ChunkIndexedPositions fallingAlongZIndex() {
		return fallingRuns.alongZIndex();
	}

	/** Lava sources the eater will turn to obsidian. Do not modify. */
	public ChunkIndexedPositions obsidianRiskIndex() {
		return obsidianRisk;
	}

	public int pendingChunkCount() {
		return pendingChunks.size();
	}

	/** Chunks in the region not scanned yet (as ChunkPos longs). Do not modify. */
	public LongOpenHashSet pendingChunks() {
		return pendingChunks;
	}

	/**
	 * Activates highlighting for the given perimeter (chunk coordinates, outermost
	 * rectangle) in the given dimension. Returns messages about config entries
	 * that could not be parsed or name tags this world does not have.
	 */
	public List<Component> activate(ResourceKey<Level> dim, ChunkPos a, ChunkPos b) {
		PeriScanConfig config = PeriScanConfig.get();
		if (!PeriScanConfig.anyZoneEnabled()) {
			// Nothing to scan; a later /peri scan reload starts from the saved profile.
			deactivate();
			return List.of();
		}
		this.dimension = dim;
		this.cornerA = a;
		this.cornerB = b;
		ScanSettings settings = config.scanSettings();
		List<Component> problems = compile(settings);

		clearScanResults();
		addPendingChunks(layout);

		// The server scans when it has PeriScan; without it, the client scans.
		// A server of another version would not read the request (see ServerPeriScan).
		remote = ServerPeriScan.canSend(ScanStartPayload.TYPE);
		if (remote) {
			// The chunks stay pending until their results arrive (onChunkResults).
			askedObsidianRisk = asksObsidianRisk(settings);
			obsidianRiskError = false;
			remoteStartNanos = System.nanoTime();
			resultZones = ALL_ZONES;
			scanId = ++requestedScanId;
			ClientPlayNetworking.send(new ScanStartPayload(scanId, dim, a, b, settings));
			return problems;
		}

		// Scan whatever is already loaded; the rest is picked up by CHUNK_LOAD.
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null && level.dimension() == dim) {
			LongIterator it = pendingChunks.iterator();
			List<LevelChunk> loaded = new ArrayList<>();
			while (it.hasNext()) {
				long key = it.nextLong();
				LevelChunk chunk = level.getChunkSource().getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key));
				if (chunk != null) {
					loaded.add(chunk);
					it.remove();
				}
			}
			for (LevelChunk chunk : loaded) {
				scanChunk(level, chunk);
			}
			// The falling lines marked by the scan are flushed at the end of the next tick.
		}
		return problems;
	}

	/**
	 * Makes the scanner of the settings, for the region and dimension of the
	 * scan. Returns messages about config entries that could not be parsed or
	 * name tags this world does not have.
	 */
	private List<Component> compile(ScanSettings settings) {
		List<String> invalidEntries = new ArrayList<>();
		this.scanner = new ZoneScanner(dimension, cornerA, cornerB, settings, invalidEntries);
		this.layout = scanner.layout();
		List<Component> problems = new ArrayList<>();
		for (String entry : invalidEntries) {
			problems.add(Component.translatable("periscan.msg.invalid_entry", entry));
		}
		for (String entry : unknownTags()) {
			problems.add(Component.translatable("periscan.msg.unknown_tag", entry));
		}
		return problems;
	}

	private boolean asksObsidianRisk(ScanSettings settings) {
		return settings.obsidianRisk() && ObsidianRiskTracker.appliesTo(dimension);
	}

	/** Marks the chunks of the layout pending, until their results arrive. */
	private void addPendingChunks(ZoneLayout chunks) {
		chunks.forEachChunk(pendingChunks::add);
	}

	/**
	 * Config entries naming tags the world does not have (usually a typo, e.g.
	 * "#minecraft:wall" for "#minecraft:walls"): such tags match nothing.
	 */
	private List<String> unknownTags() {
		Map<TagKey<Block>, String> tags = new LinkedHashMap<>();
		scanner.collectTags(tags);
		// The server sends the world's tags on join, so only known tags are bound here.
		Registry<Block> blocks = BuiltInRegistries.BLOCK;
		List<String> unknown = new ArrayList<>();
		tags.forEach((tag, entry) -> {
			if (blocks.get(tag).isEmpty()) {
				unknown.add(entry);
			}
		});
		return unknown;
	}

	/**
	 * Re-derives zones/matchers from current config and rescans, keeping the
	 * region, when the settings the scan depends on changed. Colors and what
	 * is shown are read as the highlights are drawn, so changing only those
	 * keeps the scan and what it found, the server's obsidian prediction too.
	 * When the trenches and the scanned height stay, the server is asked to go
	 * on with the scan (see change): it then only sends the eater zone and the
	 * prediction again, cut from its shared scan of the area.
	 */
	public List<Component> rescan() {
		if (!isActive()) {
			return List.of();
		}
		if (!PeriScanConfig.anyZoneEnabled()) {
			// All zones were just disabled: stop scanning (/peri scan reload starts it again).
			deactivate();
			Minecraft client = Minecraft.getInstance();
			if (client.player != null) {
				VersionCompat.sendChat(client.player, Component.translatable("periscan.msg.all_disabled"));
			}
			return List.of();
		}
		ScanSettings settings = PeriScanConfig.get().scanSettings();
		if (settings.equals(scanner.settings())) {
			return List.of();
		}
		if (remote && settings.scansTrenchesLike(scanner.settings()) && ServerPeriScan.canSend(ScanChangePayload.TYPE)) {
			return change(settings);
		}
		return activate(dimension, cornerA, cornerB);
	}

	/**
	 * Asks the server to go on with the settings, which differ from the scan's
	 * in the eater zone and the obsidian prediction alone (remote mode). The
	 * highlights stay as they are until the server answers (onScanChanged):
	 * when it took the change, the trench zones and the falling-block runs are
	 * kept, and the eater zone and the prediction come again; otherwise every
	 * chunk does, as after activate.
	 */
	private List<Component> change(ScanSettings settings) {
		List<Component> problems = compile(settings);
		changeAsksObsidianRisk = asksObsidianRisk(settings);
		changeNanos = System.nanoTime();
		ClientPlayNetworking.send(new ScanChangePayload(
				new ScanStartPayload(++requestedScanId, dimension, cornerA, cornerB, settings)));
		return problems;
	}

	/**
	 * The server's answer to a change of settings (remote mode). The results
	 * of the scan before it were taken until now; the scan's own follow.
	 * An answer to a change made before the last one is taken as well, so the
	 * results numbered with it are: the server sends them before the next answer.
	 */
	private void onScanChanged(ScanChangedPayload changed) {
		if (!remote || changed.scanId() <= scanId || changed.scanId() > requestedScanId) {
			return; // a change of a scan replaced since
		}
		scanId = changed.scanId();
		askedObsidianRisk = changeAsksObsidianRisk;
		obsidianRiskError = false;
		remoteStartNanos = changeNanos;
		obsidianRisk.clear();
		pendingChunks.clear();
		if (changed.kept()) {
			resultZones = Zone.EATER.mask();
			highlights.get(Zone.EATER).clear();
			addPendingChunks(ZoneLayout.of(cornerA, cornerB,
					ZoneLayout.Settings.from(scanner.settings()).eaterOnly()));
		} else {
			resultZones = ALL_ZONES;
			clearScanResults();
			addPendingChunks(layout);
		}
	}

	public void deactivate() {
		if (remote && ServerPeriScan.canSend(ScanStopPayload.TYPE)) {
			ClientPlayNetworking.send(ScanStopPayload.INSTANCE);
		}
		clear();
	}

	/** Forgets the scan without telling the server. */
	private void clear() {
		remote = false;
		scanner = null;
		layout = null;
		dimension = null;
		cornerA = null;
		cornerB = null;
		dormantNoticePending = false;
		clearScanResults();
	}

	private void clearScanResults() {
		for (ChunkIndexedPositions set : highlights.values()) {
			set.clear();
		}
		fallingRuns.clear();
		obsidianRisk.clear();
		pendingChunks.clear();
		changedBlocks.clear();
	}

	private void onChunkLoad(ClientLevel level, LevelChunk chunk) {
		// In remote mode the server scans the chunks (onChunkResults).
		if (remote || layout == null || level.dimension() != dimension || !layout.intersectsChunk(chunk.getPos())) {
			return;
		}
		pendingChunks.remove(ChunkPosCompat.chunkKey(chunk.getPos()));
		// Remove stale highlights from this chunk before rescanning it (covers
		// changes that happened while the chunk was unloaded).
		clearChunkHighlights(chunk.getPos());
		// Only marks falling lines dirty: many chunks can load in one tick, and the
		// lines span the whole region, so they are recomputed once in onTick.
		scanChunk(level, chunk);
	}

	/**
	 * Called for every block state change on the client (server updates and the
	 * player's own predicted changes; see ClientLevelMixin). Only remembers the
	 * position: a burst of changes (an explosion, a section update) is applied
	 * once at the end of the tick, from the block states as they are then.
	 */
	public void onBlockChanged(ClientLevel level, BlockPos pos) {
		if (remote || layout == null || level.dimension() != dimension || !layout.containsColumn(pos.getX(), pos.getZ())) {
			return;
		}
		changedBlocks.add(pos.asLong());
	}

	/** Brings the highlights of the blocks changed this tick up to date. */
	private void applyBlockChanges(ClientLevel level) {
		if (changedBlocks.isEmpty()) {
			return;
		}
		int minY = scanner.minY(level);
		int maxY = scanner.maxY(level);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		LongIterator it = changedBlocks.iterator();
		while (it.hasNext()) {
			long key = it.nextLong();
			int x = BlockPos.getX(key);
			int y = BlockPos.getY(key);
			int z = BlockPos.getZ(key);
			// A chunk that is not scanned yet gets all its blocks when it is.
			if (pendingChunks.contains(ChunkPosCompat.chunkKey(new ChunkPos(x >> 4, z >> 4)))
					|| !level.getChunkSource().hasChunk(x >> 4, z >> 4)) {
				continue;
			}
			if (y >= minY && y <= maxY) {
				updateHighlights(level, pos.set(x, y, z));
			}
			scanner.markFallingRun(fallingRuns, x, y, z, minY, maxY);
		}
		changedBlocks.clear();
	}

	/** Re-evaluates a single block for every zone, like scanChunk does for a whole chunk. */
	private void updateHighlights(ClientLevel level, BlockPos pos) {
		long key = pos.asLong();
		for (ChunkIndexedPositions set : highlights.values()) {
			set.remove(key);
		}
		scanner.scanBlock(pos.getX(), pos.getY(), pos.getZ(), level.getBlockState(pos), addHighlight);
	}

	/** Chunks the server scanned (remote mode): their highlights replace what the chunks had. */
	private void onChunkResults(ChunkResultsPayload results) {
		if (!remote || results.scanId() != scanId) {
			return; // results of a scan stopped or replaced since
		}
		// The falling-block runs of the chunks come separately (onFallingRuns).
		// After a change of settings the server kept, the other zones are as they were.
		for (long key : results.emptyChunks()) {
			pendingChunks.remove(key);
			for (Zone zone : Zone.VALUES) {
				if ((resultZones & zone.mask()) != 0) {
					highlights.get(zone).removeChunk(ChunkPos.getX(key), ChunkPos.getZ(key));
				}
			}
		}
		for (ChunkResultsPayload.ChunkHighlights chunk : results.chunks()) {
			pendingChunks.remove(ChunkPosCompat.chunkKey(chunk.chunkX(), chunk.chunkZ()));
			for (Zone zone : Zone.VALUES) {
				if ((resultZones & zone.mask()) != 0) {
					replaceChunk(highlights.get(zone), chunk.chunkX(), chunk.chunkZ(), chunk.positions()[zone.ordinal()]);
				}
			}
		}
	}

	/** Falling-block runs the server worked out (remote mode), for the chunks whose runs changed. */
	private void onFallingRuns(FallingRunsPayload runs) {
		if (!remote || runs.scanId() != scanId) {
			return;
		}
		for (FallingRunsPayload.ChunkRuns chunk : runs.chunks()) {
			fallingRuns.replaceChunk(true, chunk.chunkX(), chunk.chunkZ(), chunk.alongX());
			fallingRuns.replaceChunk(false, chunk.chunkX(), chunk.chunkZ(), chunk.alongZ());
		}
	}

	/** The obsidian prediction of the server (remote mode), for the chunks whose prediction changed. */
	private void onObsidianRisk(ObsidianRiskPayload risk) {
		if (!remote || risk.scanId() != scanId) {
			return;
		}
		for (ObsidianRiskPayload.ChunkLava chunk : risk.chunks()) {
			replaceChunk(obsidianRisk, chunk.chunkX(), chunk.chunkZ(), chunk.positions());
		}
	}

	/**
	 * The server is working out an area of the obsidian prediction (remote
	 * mode), shown above the hotbar like the chunks the server has left to
	 * scan. It comes about once a second, and the message fades out a few
	 * seconds after the last.
	 */
	private void onObsidianRiskProgress(ObsidianRiskProgressPayload progress) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (!remote || progress.scanId() != scanId || player == null) {
			return;
		}
		VersionCompat.sendOverlay(player, progress.passY().isPresent()
				? Component.translatable("periscan.msg.obsidian_risk_predicting_y", progress.passY().getAsInt())
				: Component.translatable("periscan.msg.obsidian_risk_predicting"));
	}

	private static void replaceChunk(ChunkIndexedPositions set, int chunkX, int chunkZ, long[] positions) {
		set.removeChunk(chunkX, chunkZ);
		for (long pos : positions) {
			set.add(pos);
		}
	}

	/** Blocks of scanned chunks that changed on the server (remote mode), with their zones now. */
	private void onBlockUpdates(BlockUpdatesPayload updates) {
		if (!remote || updates.scanId() != scanId) {
			return;
		}
		long[] positions = updates.positions();
		byte[] zoneMasks = updates.zoneMasks();
		for (int i = 0; i < positions.length; i++) {
			for (Zone zone : Zone.VALUES) {
				ChunkIndexedPositions set = highlights.get(zone);
				if ((zoneMasks[i] & zone.mask()) != 0) {
					set.add(positions[i]);
				} else {
					set.remove(positions[i]);
				}
			}
		}
	}

	/**
	 * The server has scanned every chunk it could (remote mode). The chunks it
	 * could not scan are no longer pending, so they show no box; the chat says
	 * how many there are.
	 */
	private void onScanFinished(ScanFinishedPayload finished) {
		if (!remote || finished.scanId() != scanId) {
			return;
		}
		for (long key : finished.ungenerated()) {
			pendingChunks.remove(key);
		}
		for (long key : finished.unreadable()) {
			pendingChunks.remove(key);
		}
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		double seconds = (System.nanoTime() - remoteStartNanos) / 1e9;
		VersionCompat.sendChat(player, Component.translatable("periscan.msg.remote_scan_finished",
				String.format(Locale.ROOT, "%.1f", seconds)));
		// Red, like the errors of the /peri command: part of the region was not scanned.
		if (finished.ungenerated().length > 0) {
			VersionCompat.sendChat(player, Component.translatable("periscan.msg.ungenerated_chunks",
					finished.ungenerated().length).withStyle(ChatFormatting.RED));
		}
		if (finished.unreadable().length > 0) {
			VersionCompat.sendChat(player, Component.translatable("periscan.msg.unreadable_chunks",
					finished.unreadable().length).withStyle(ChatFormatting.RED));
		}
		// Not an error: the prediction is the server's to offer, and this one does not.
		// When its config is wrong, the player was told so when the scan started.
		if (askedObsidianRisk && !finished.obsidianRisk() && !obsidianRiskError) {
			VersionCompat.sendChat(player, Component.translatable("periscan.msg.obsidian_risk_off")
					.withStyle(ChatFormatting.YELLOW));
		}
	}

	/**
	 * The server scans without the obsidian prediction, as its config is wrong
	 * (remote mode). The rest of the scan goes on; /peri scan reload asks for
	 * the prediction again once the server's admin has fixed the config.
	 */
	private void onObsidianRiskError(ObsidianRiskErrorPayload error) {
		if (!remote || error.scanId() != scanId) {
			return;
		}
		obsidianRiskError = true;
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) {
			TranslatableMessage reason = error.reason();
			// Yellow, like obsidian_risk_off: the scan itself goes on.
			VersionCompat.sendChat(player, Component.translatable("periscan.msg.obsidian_risk_config_warning",
					Component.translatable(reason.key(), reason.args().toArray())).withStyle(ChatFormatting.YELLOW));
		}
	}

	/**
	 * The server did not start the scan (remote mode; only PeriScan 2.3.0
	 * servers refuse, see ScanRefusedPayload): the scan ends here, as with
	 * /peri scan clear, and /peri scan reload tries it again once the server's
	 * admin has fixed its config.
	 */
	private void onScanRefused(ScanRefusedPayload refused) {
		if (!remote || refused.scanId() != scanId) {
			return;
		}
		clear();
		LocalPlayer player = Minecraft.getInstance().player;
		if (player != null) {
			TranslatableMessage reason = refused.reason();
			VersionCompat.sendChat(player, Component.translatable("periscan.msg.obsidian_risk_config_error",
					Component.translatable(reason.key(), reason.args().toArray())).withStyle(ChatFormatting.RED));
		}
	}

	private void clearChunkHighlights(ChunkPos pos) {
		for (ChunkIndexedPositions set : highlights.values()) {
			set.removeChunk(ChunkPosCompat.chunkX(pos), ChunkPosCompat.chunkZ(pos));
		}
		fallingRuns.clearChunk(ChunkPosCompat.chunkX(pos), ChunkPosCompat.chunkZ(pos));
	}

	private void scanChunk(ClientLevel level, LevelChunk chunk) {
		ChunkPos cp = chunk.getPos();
		int chunkX = ChunkPosCompat.chunkX(cp);
		int chunkZ = ChunkPosCompat.chunkZ(cp);
		int minY = scanner.minY(level);
		int maxY = scanner.maxY(level);
		if (!scanner.scanChunk(chunkX, chunkZ, chunk.getSections(), chunk.getMinSectionY(), minY, maxY, addHighlight)) {
			return;
		}
		scanner.markFallingRuns(fallingRuns, chunkX, chunkZ, minY, maxY, blockView(level), false);
	}

	private void flushFallingLines(ClientLevel level) {
		fallingRuns.flush(blockView(level), layout.region(), scanner.fallingRunLength());
	}

	/**
	 * Classifies blocks for the falling-run tracker straight from chunk sections.
	 * Caches the last chunk, as the tracker walks lines block by block.
	 */
	private static FallingRunTracker.BlockView blockView(ClientLevel level) {
		return new FallingRunTracker.BlockView() {
			private int chunkX = Integer.MIN_VALUE;
			private int chunkZ = Integer.MIN_VALUE;
			private LevelChunk chunk;

			@Override
			public FallingRunTracker.RunBlock at(int x, int y, int z) {
				if (x >> 4 != chunkX || z >> 4 != chunkZ) {
					chunkX = x >> 4;
					chunkZ = z >> 4;
					chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
				}
				if (chunk == null) {
					return null;
				}
				LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
				return section.hasOnlyAir() ? FallingRunTracker.RunBlock.SKIPS
						: FallingRunTracker.RunBlock.of(section.getBlockState(x & 15, y & 15, z & 15));
			}
		};
	}

	/**
	 * The scanner of the active scan, which holds the settings the scan
	 * started with; null while no scan is active.
	 */
	public ZoneScanner scanner() {
		return scanner;
	}

	private void onTick(Minecraft client) {
		if (client.level == null) {
			return;
		}
		if (dormantNoticePending && client.player != null) {
			dormantNoticePending = false;
			VersionCompat.sendChat(client.player, Component.translatable("periscan.msg.region_available"));
		}
		if (layout == null || client.level.dimension() != dimension) {
			return;
		}
		tickCounter++;

		// In remote mode the highlights come from the server as they are.
		if (!remote) {
			applyBlockChanges(client.level);

			// Safety net for the removal side: drop highlights whose block no longer
			// matches, in case a change bypassed onBlockChanged or the world's tags
			// changed. Block changes normally update the highlights right away.
			if (tickCounter % VALIDATE_INTERVAL_TICKS == 0) {
				validateHighlights(client.level);
			}

			// Everything above (and chunk loads since the last tick) only marked falling
			// lines dirty; recompute them once. Dirty lines wait here while the player is
			// in another dimension; they are evaluated against whatever is loaded then.
			flushFallingLines(client.level);
		}

		if (!pendingChunks.isEmpty() && tickCounter % 20 == 0 && client.player != null) {
			// Remote: the server scans every chunk on its own; local: only chunks this client loads get scanned.
			VersionCompat.sendOverlay(client.player, Component.translatable(
					remote ? "periscan.msg.remote_pending_chunks" : "periscan.msg.pending_chunks", pendingChunks.size()));
		}
	}

	private void validateHighlights(ClientLevel level) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (Zone zone : Zone.VALUES) {
			ZoneMatcher matcher = scanner.matcher(zone);
			highlights.get(zone).removeIf(key -> {
				pos.set(BlockPos.getX(key), BlockPos.getY(key), BlockPos.getZ(key));
				if (!level.getChunkSource().hasChunk(pos.getX() >> 4, pos.getZ() >> 4)) {
					return false; // keep cached highlights for unloaded chunks
				}
				return !matcher.matches(level.getBlockState(pos), pos.getX(), pos.getZ());
			});
		}
		validateFallingHighlights(level);
	}

	/** Re-checks highlighted falling blocks and marks the lines of replaced ones dirty. */
	private void validateFallingHighlights(ClientLevel level) {
		fallingRuns.markChangedHighlights(blockView(level));
	}

}
