package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.zone.Zone;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to client: the highlights of scanned chunks, each replacing what the
 * client had for its chunk. Every scanned chunk is sent once in one of these,
 * even one without highlights, so the client knows it is scanned: those are
 * only listed, a few bytes for a whole column of them (see {@link CompactCodec}).
 *
 * @param scanId      the scan request (ScanStartPayload) these results belong to
 * @param emptyChunks the scanned chunks (ChunkPos longs) without highlights; read back sorted
 * @param chunks      the scanned chunks with highlights
 */
public record ChunkResultsPayload(int scanId, long[] emptyChunks, List<ChunkHighlights> chunks)
		implements CustomPacketPayload {

	/**
	 * The highlights of one chunk.
	 *
	 * @param positions the highlighted blocks (BlockPos longs, all in the chunk)
	 *                  of each zone, indexed by Zone.ordinal(); read back sorted
	 */
	public record ChunkHighlights(int chunkX, int chunkZ, long[][] positions) {
		public ChunkHighlights {
			if (positions.length != Zone.VALUES.length) {
				throw new IllegalArgumentException("one position array per zone expected, got " + positions.length);
			}
		}
	}

	public static final Type<ChunkResultsPayload> TYPE = new Type<>(PeriScan.id("chunk_results"));

	public static final StreamCodec<FriendlyByteBuf, ChunkResultsPayload> CODEC =
			StreamCodec.ofMember(ChunkResultsPayload::write, ChunkResultsPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		CompactCodec.writeChunks(buf, emptyChunks);
		buf.writeVarInt(chunks.size());
		for (ChunkHighlights chunk : chunks) {
			CompactCodec.writeSigned(buf, chunk.chunkX());
			CompactCodec.writeSigned(buf, chunk.chunkZ());
			for (long[] zonePositions : chunk.positions()) {
				CompactCodec.writePositions(buf, chunk.chunkX(), chunk.chunkZ(), zonePositions);
			}
		}
	}

	private static ChunkResultsPayload read(FriendlyByteBuf buf) {
		int scanId = buf.readVarInt();
		long[] emptyChunks = CompactCodec.readChunks(buf);
		int count = buf.readVarInt();
		// Each chunk takes a byte for each coordinate and zone at least.
		if (count < 0 || count > buf.readableBytes() / (2 + Zone.VALUES.length)) {
			throw new DecoderException(count + " chunks in " + buf.readableBytes() + " bytes");
		}
		List<ChunkHighlights> chunks = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			int chunkX = CompactCodec.readSigned(buf);
			int chunkZ = CompactCodec.readSigned(buf);
			long[][] positions = new long[Zone.VALUES.length][];
			for (int zone = 0; zone < positions.length; zone++) {
				positions[zone] = CompactCodec.readPositions(buf, chunkX, chunkZ);
			}
			chunks.add(new ChunkHighlights(chunkX, chunkZ, positions));
		}
		return new ChunkResultsPayload(scanId, emptyChunks, chunks);
	}

	@Override
	public Type<ChunkResultsPayload> type() {
		return TYPE;
	}
}
