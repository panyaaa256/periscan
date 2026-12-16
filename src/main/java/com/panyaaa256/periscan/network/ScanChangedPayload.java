package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: the answer to a {@link ScanChangePayload}, sent before
 * any result of the scan it numbers.
 *
 * @param scanId the scan of the ScanChangePayload
 * @param kept   whether the scan went on with the new settings: the client
 *               keeps the highlights of the trench zones and the falling-block
 *               runs, and the eater zone and the obsidian prediction are sent
 *               again. The ChunkResultsPayloads of the scan then only carry
 *               the eater zone. Otherwise the scan was replaced, as by a
 *               ScanStartPayload, and every chunk is sent again
 */
public record ScanChangedPayload(int scanId, boolean kept) implements CustomPacketPayload {

	public static final Type<ScanChangedPayload> TYPE = new Type<>(PeriScan.id("scan_changed"));

	public static final StreamCodec<FriendlyByteBuf, ScanChangedPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, ScanChangedPayload::scanId,
			ByteBufCodecs.BOOL, ScanChangedPayload::kept,
			ScanChangedPayload::new);

	@Override
	public Type<ScanChangedPayload> type() {
		return TYPE;
	}
}
