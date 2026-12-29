package com.panyaaa256.periscan.scan;

import com.panyaaa256.periscan.network.ChunkResultsPayload;
import com.panyaaa256.periscan.network.ScanChangePayload;
import com.panyaaa256.periscan.network.ScanChangedPayload;
import com.panyaaa256.periscan.network.ScanStartPayload;
import com.panyaaa256.periscan.zone.ScanSettings;
import com.panyaaa256.periscan.zone.ScanSettings.BlockZone;
import com.panyaaa256.periscan.zone.Zone;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The region is 3x3 chunks at the origin; the server is played by the test. */
class RemoteScanTest {
	private static final long TRENCH_BLOCK = BlockPos.asLong(1, 0, 20);
	private static final long EATER_BLOCK = BlockPos.asLong(8, 0, 20);

	private static ScanRegion region;

	private final List<CustomPacketPayload> sent = new ArrayList<>();
	private final ScanResults results = new ScanResults();
	private RemoteScan scan;
	private int startId;
	private int regionChunks;

	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		// In some versions loading these classes touches the registries, so Minecraft must be booted first.
		region = new ScanRegion(Level.OVERWORLD, new ChunkPos(0, 0), new ChunkPos(2, 2));
	}

	@BeforeEach
	void start() {
		ZoneScanner scanner = scanner("minecraft:obsidian");
		results.addPendingChunks(scanner.layout());
		regionChunks = results.pendingChunks().size();
		scan = new RemoteScan(region, scanner, results, sent::add);
		scan.start();
		startId = ((ScanStartPayload) sent.get(0)).scanId();
		// The chunk of both blocks, as scanned with the first settings.
		scan.onChunkResults(chunk(startId, TRENCH_BLOCK, EATER_BLOCK));
	}

	private static ZoneScanner scanner(String eaterBlock) {
		ScanSettings settings = new ScanSettings(
				new ScanSettings.Trenches(12, 3, new BlockZone(true, List.of("minecraft:lava"), false),
						new BlockZone(true, List.of("#periscan:immovable"), false), false, List.of(), 10),
				128, -40, new BlockZone(true, List.of(eaterBlock), false), false);
		return new ZoneScanner(region.dimension(), region.cornerA(), region.cornerB(), settings, new ArrayList<>());
	}

	/** The results of the chunk 0, 1 with one block in the trench inner zone and one in the eater zone. */
	private static ChunkResultsPayload chunk(int scanId, long trench, long eater) {
		long[][] positions = new long[Zone.VALUES.length][0];
		positions[Zone.TRENCH_INNER.ordinal()] = new long[] {trench};
		positions[Zone.EATER.ordinal()] = new long[] {eater};
		return new ChunkResultsPayload(scanId, new long[0],
				List.of(new ChunkResultsPayload.ChunkHighlights(0, 1, positions)));
	}

	private int change() {
		scan.change(scanner("minecraft:dirt"));
		return ((ScanChangePayload) sent.get(sent.size() - 1)).scan().scanId();
	}

	private boolean has(Zone zone, long pos) {
		return results.zone(zone).positions().contains(pos);
	}

	@Test
	void takesTheResultsOfItsRequest() {
		assertTrue(has(Zone.TRENCH_INNER, TRENCH_BLOCK));
		assertTrue(has(Zone.EATER, EATER_BLOCK));
		assertEquals(regionChunks - 1, results.pendingChunks().size(), "the chunk is no longer pending");
	}

	@Test
	void dropsTheResultsOfOlderRequests() {
		scan.onChunkResults(chunk(startId - 1, BlockPos.asLong(2, 5, 20), EATER_BLOCK));
		assertFalse(has(Zone.TRENCH_INNER, BlockPos.asLong(2, 5, 20)));
	}

	@Test
	void keepsTheResultsUntilTheServerAnswersAChange() {
		int changeId = change();
		assertTrue(changeId > startId);
		assertTrue(has(Zone.EATER, EATER_BLOCK));
		assertTrue(scan.takes(startId));
		assertFalse(scan.takes(changeId));
	}

	@Test
	void aKeptChangeOnlyReplacesTheEaterZone() {
		int changeId = change();
		scan.onScanChanged(new ScanChangedPayload(changeId, true));
		assertTrue(has(Zone.TRENCH_INNER, TRENCH_BLOCK));
		assertFalse(has(Zone.EATER, EATER_BLOCK));
		assertEquals(9, results.pendingChunks().size(), "every chunk has some of the eater area");

		long found = BlockPos.asLong(9, 0, 20);
		scan.onChunkResults(chunk(changeId, BlockPos.asLong(2, 5, 20), found));
		assertTrue(has(Zone.EATER, found));
		assertTrue(has(Zone.TRENCH_INNER, TRENCH_BLOCK), "the trench zones stay as they were");
		assertFalse(has(Zone.TRENCH_INNER, BlockPos.asLong(2, 5, 20)));
	}

	@Test
	void aChangeTheServerDidNotKeepStartsAnew() {
		int changeId = change();
		scan.onScanChanged(new ScanChangedPayload(changeId, false));
		assertFalse(has(Zone.TRENCH_INNER, TRENCH_BLOCK));
		assertFalse(has(Zone.EATER, EATER_BLOCK));
		assertEquals(regionChunks, results.pendingChunks().size());
		scan.onChunkResults(chunk(changeId, TRENCH_BLOCK, EATER_BLOCK));
		assertTrue(has(Zone.TRENCH_INNER, TRENCH_BLOCK));
	}

	@Test
	void anAnswerOfAReplacedScanIsIgnored() {
		int changeId = change();
		scan.onScanChanged(new ScanChangedPayload(changeId + 1, false));
		scan.onScanChanged(new ScanChangedPayload(startId, false));
		assertTrue(has(Zone.TRENCH_INNER, TRENCH_BLOCK));
	}
}
