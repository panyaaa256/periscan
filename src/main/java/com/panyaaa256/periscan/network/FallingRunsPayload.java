package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to client: the falling-block run highlights of the chunks whose runs
 * changed. The client replaces what it had for each listed chunk.
 *
 * @param scanId the scan request (ScanStartPayload) this belongs to
 */
public record FallingRunsPayload(int scanId, List<ChunkRuns> chunks) implements CustomPacketPayload {

	/** The highlighted blocks (BlockPos longs, all in the chunk) of one chunk, by run direction; read back sorted. */
	public record ChunkRuns(int chunkX, int chunkZ, long[] alongX, long[] alongZ) {
	}

	public static final Type<FallingRunsPayload> TYPE = new Type<>(PeriScan.id("falling_runs"));

	public static final StreamCodec<FriendlyByteBuf, FallingRunsPayload> CODEC =
			StreamCodec.ofMember(FallingRunsPayload::write, FallingRunsPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		buf.writeVarInt(chunks.size());
		for (ChunkRuns chunk : chunks) {
			CompactCodec.writeSigned(buf, chunk.chunkX());
			CompactCodec.writeSigned(buf, chunk.chunkZ());
			CompactCodec.writePositions(buf, chunk.chunkX(), chunk.chunkZ(), chunk.alongX());
			CompactCodec.writePositions(buf, chunk.chunkX(), chunk.chunkZ(), chunk.alongZ());
		}
	}

	private static FallingRunsPayload read(FriendlyByteBuf buf) {
		int scanId = buf.readVarInt();
		int count = buf.readVarInt();
		// Each chunk takes 4 bytes at least.
		if (count < 0 || count > buf.readableBytes() / 4) {
			throw new DecoderException(count + " chunks in " + buf.readableBytes() + " bytes");
		}
		List<ChunkRuns> chunks = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			int chunkX = CompactCodec.readSigned(buf);
			int chunkZ = CompactCodec.readSigned(buf);
			chunks.add(new ChunkRuns(chunkX, chunkZ, CompactCodec.readPositions(buf, chunkX, chunkZ),
					CompactCodec.readPositions(buf, chunkX, chunkZ)));
		}
		return new FallingRunsPayload(scanId, chunks);
	}

	@Override
	public Type<FallingRunsPayload> type() {
		return TYPE;
	}
}
