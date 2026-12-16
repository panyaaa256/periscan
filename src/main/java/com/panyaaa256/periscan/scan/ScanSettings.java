package com.panyaaa256.periscan.scan;

import io.netty.buffer.ByteBuf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.List;

/**
 * The config values a scan depends on. The client builds it from its config
 * (PeriScanConfig, which only exists on the client) and sends it to the server
 * with a scan request, so the zones and matchers can be compiled from it on
 * either side. Display settings (colors, visibility) are not part of it.
 *
 * @param trenches     the trenches and their zones, or null for none: the
 *                     eater zone then covers the whole region (see
 *                     {@link #eaterOnly}). A scan request always has them
 * @param scanMaxY     highest scanned Y (inclusive), before clamping to the world
 * @param scanMinY     lowest scanned Y (inclusive), before raising to the
 *                     dimension's floor; also the lowest lava the obsidian
 *                     prediction looks at
 * @param obsidianRisk whether the scan asks for the obsidian prediction
 *                     (server scans only; the server has its settings)
 */
public record ScanSettings(Trenches trenches, int scanMaxY, int scanMinY, BlockZone eater,
		boolean waterloggedExcludePushDestroy, List<String> waterloggedBlacklist, boolean obsidianRisk) {

	private static final StreamCodec<ByteBuf, List<String>> ENTRIES = ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list());

	public static final StreamCodec<FriendlyByteBuf, ScanSettings> STREAM_CODEC =
			StreamCodec.ofMember(ScanSettings::write, ScanSettings::read);

	/** A zone highlighting configured blocks (block ids or tags, as in the config). */
	public record BlockZone(boolean enabled, List<String> blocks, boolean waterlogged) {

		private void write(FriendlyByteBuf buf) {
			buf.writeBoolean(enabled);
			ENTRIES.encode(buf, blocks);
			buf.writeBoolean(waterlogged);
		}

		private static BlockZone read(FriendlyByteBuf buf) {
			return new BlockZone(buf.readBoolean(), readEntries(buf), buf.readBoolean());
		}
	}

	/**
	 * The trenches along the region's edges, and their zones.
	 *
	 * @param northSouthWidth  trench thickness along Z
	 * @param eastWestWidth    trench thickness along X
	 * @param outer            the zone of the lines on both sides of each trench
	 * @param inner            the zone of the trenches themselves
	 * @param bottom           whether the bottom trench zone is scanned
	 * @param fenceBlocks      trench inner entries only highlighted in the fence lanes
	 * @param fallingRunLength how many falling blocks in a row the trench inner zone highlights
	 * @param inEaterArea      whether the eater zone covers the trenches too
	 */
	public record Trenches(int northSouthWidth, int eastWestWidth, BlockZone outer, BlockZone inner,
			boolean bottom, List<String> fenceBlocks, int fallingRunLength, boolean inEaterArea) {
	}

	/**
	 * The settings of a scan of the eater zone alone, over the whole region
	 * and every layer of the dimension, without the obsidian prediction: what
	 * a shared scan finds before each player's settings cut it (see
	 * SharedScan). It is never sent, as a scan request has trenches.
	 */
	public static ScanSettings eaterOnly(BlockZone eater, boolean waterloggedExcludePushDestroy,
			List<String> waterloggedBlacklist) {
		return new ScanSettings(null, Integer.MAX_VALUE, Integer.MIN_VALUE, eater, waterloggedExcludePushDestroy,
				waterloggedBlacklist, false);
	}

	/** These settings with the eater zone replaced. */
	public ScanSettings withEater(BlockZone eater) {
		return new ScanSettings(trenches, scanMaxY, scanMinY, eater, waterloggedExcludePushDestroy,
				waterloggedBlacklist, obsidianRisk);
	}

	/** How many falling blocks in a row the trench inner zone highlights; 0 without trenches. */
	public int fallingRunLength() {
		return trenches == null ? 0 : trenches.fallingRunLength();
	}

	// The fields are in the order PeriScan has always sent them, so older
	// servers and clients read them: the trenches' are not grouped.
	private void write(FriendlyByteBuf buf) {
		if (trenches == null) {
			throw new IllegalStateException("A scan without trenches is not sent");
		}
		buf.writeVarInt(trenches.northSouthWidth());
		buf.writeVarInt(trenches.eastWestWidth());
		buf.writeVarInt(scanMaxY);
		buf.writeVarInt(scanMinY);
		trenches.outer().write(buf);
		trenches.inner().write(buf);
		buf.writeBoolean(trenches.bottom());
		eater.write(buf);
		ENTRIES.encode(buf, trenches.fenceBlocks());
		buf.writeVarInt(trenches.fallingRunLength());
		buf.writeBoolean(trenches.inEaterArea());
		buf.writeBoolean(waterloggedExcludePushDestroy);
		ENTRIES.encode(buf, waterloggedBlacklist);
		buf.writeBoolean(obsidianRisk);
	}

	private static ScanSettings read(FriendlyByteBuf buf) {
		int northSouthWidth = buf.readVarInt();
		int eastWestWidth = buf.readVarInt();
		int scanMaxY = buf.readVarInt();
		int scanMinY = buf.readVarInt();
		BlockZone outer = BlockZone.read(buf);
		BlockZone inner = BlockZone.read(buf);
		boolean bottom = buf.readBoolean();
		BlockZone eater = BlockZone.read(buf);
		List<String> fenceBlocks = readEntries(buf);
		int fallingRunLength = buf.readVarInt();
		boolean inEaterArea = buf.readBoolean();
		return new ScanSettings(new Trenches(northSouthWidth, eastWestWidth, outer, inner, bottom, fenceBlocks,
				fallingRunLength, inEaterArea), scanMaxY, scanMinY, eater, buf.readBoolean(), readEntries(buf),
				buf.readBoolean());
	}

	// Copied, like PeriScanConfig.scanSettings() does, so the lists cannot change.
	private static List<String> readEntries(FriendlyByteBuf buf) {
		return List.copyOf(ENTRIES.decode(buf));
	}
}
