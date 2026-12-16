package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server: the player changed settings of the scan they have, and the
 * trenches and the scanned height stay as they are (see
 * {@link com.panyaaa256.periscan.scan.ScanSettings#scansTrenchesLike}). The
 * server answers with a {@link ScanChangedPayload}, before any result of the
 * scan: when the scan takes the eater zone and the obsidian prediction from
 * the server's shared scan and has sent every chunk, it goes on with the new
 * settings and only sends the eater zone and the prediction again, cut from
 * the shared scan; otherwise it replaces the scan, as a
 * {@link ScanStartPayload} does.
 *
 * <p>A server without this payload (PeriScan 2.7.0) is sent a
 * ScanStartPayload instead: the client checks that the server takes this one.
 *
 * @param scan the scan as with the new settings, numbered anew
 */
public record ScanChangePayload(ScanStartPayload scan) implements CustomPacketPayload {

	public static final Type<ScanChangePayload> TYPE = new Type<>(PeriScan.id("scan_change"));

	public static final StreamCodec<FriendlyByteBuf, ScanChangePayload> CODEC =
			ScanStartPayload.CODEC.map(ScanChangePayload::new, ScanChangePayload::scan);

	@Override
	public Type<ScanChangePayload> type() {
		return TYPE;
	}
}
