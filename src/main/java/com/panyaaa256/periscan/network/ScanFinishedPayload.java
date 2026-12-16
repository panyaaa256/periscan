package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: every chunk of the region has had its turn. Every chunk
 * not listed here has been sent in a ChunkResultsPayload. The lists are
 * written as sets (see {@link CompactCodec}), and read back sorted.
 *
 * @param scanId      the scan request (ScanStartPayload) this belongs to
 * @param ungenerated chunks (ChunkPos longs) not generated yet (or only partly), so not scanned
 * @param unreadable  chunks whose saved data could not be read, so not scanned
 * @param obsidianRisk whether the server works out the obsidian prediction of
 *                    this scan: the scan asked for it and the server has it on
 */
public record ScanFinishedPayload(int scanId, long[] ungenerated, long[] unreadable, boolean obsidianRisk) implements CustomPacketPayload {

	public static final Type<ScanFinishedPayload> TYPE = new Type<>(PeriScan.id("scan_finished"));

	public static final StreamCodec<FriendlyByteBuf, ScanFinishedPayload> CODEC =
			StreamCodec.ofMember(ScanFinishedPayload::write, ScanFinishedPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		CompactCodec.writeChunks(buf, ungenerated);
		CompactCodec.writeChunks(buf, unreadable);
		buf.writeBoolean(obsidianRisk);
	}

	private static ScanFinishedPayload read(FriendlyByteBuf buf) {
		int scanId = buf.readVarInt();
		long[] ungenerated = CompactCodec.readChunks(buf);
		long[] unreadable = CompactCodec.readChunks(buf);
		return new ScanFinishedPayload(scanId, ungenerated, unreadable, buf.readBoolean());
	}

	@Override
	public Type<ScanFinishedPayload> type() {
		return TYPE;
	}
}
