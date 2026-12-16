package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to client: the lava sources the world eater will turn to obsidian,
 * for the chunks whose prediction changed. The client replaces what it had
 * for each listed chunk.
 *
 * @param scanId the scan request (ScanStartPayload) this belongs to
 */
public record ObsidianRiskPayload(int scanId, List<ChunkLava> chunks) implements CustomPacketPayload {

	/** The lava sources at risk (BlockPos longs, all in the chunk) of one chunk; read back sorted. */
	public record ChunkLava(int chunkX, int chunkZ, long[] positions) {
	}

	public static final Type<ObsidianRiskPayload> TYPE = new Type<>(PeriScan.id("obsidian_risk"));

	public static final StreamCodec<FriendlyByteBuf, ObsidianRiskPayload> CODEC =
			StreamCodec.ofMember(ObsidianRiskPayload::write, ObsidianRiskPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		buf.writeVarInt(chunks.size());
		for (ChunkLava chunk : chunks) {
			CompactCodec.writeSigned(buf, chunk.chunkX());
			CompactCodec.writeSigned(buf, chunk.chunkZ());
			CompactCodec.writePositions(buf, chunk.chunkX(), chunk.chunkZ(), chunk.positions());
		}
	}

	private static ObsidianRiskPayload read(FriendlyByteBuf buf) {
		int scanId = buf.readVarInt();
		int count = buf.readVarInt();
		// Each chunk takes 3 bytes at least.
		if (count < 0 || count > buf.readableBytes() / 3) {
			throw new DecoderException(count + " chunks in " + buf.readableBytes() + " bytes");
		}
		List<ChunkLava> chunks = new ArrayList<>(count);
		for (int i = 0; i < count; i++) {
			int chunkX = CompactCodec.readSigned(buf);
			int chunkZ = CompactCodec.readSigned(buf);
			chunks.add(new ChunkLava(chunkX, chunkZ, CompactCodec.readPositions(buf, chunkX, chunkZ)));
		}
		return new ObsidianRiskPayload(scanId, chunks);
	}

	@Override
	public Type<ObsidianRiskPayload> type() {
		return TYPE;
	}
}
