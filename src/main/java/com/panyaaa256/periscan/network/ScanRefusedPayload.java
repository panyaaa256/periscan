package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: the server did not start the scan, and nothing of it
 * follows. PeriScan 2.3.0 sends it when the scan asks for the obsidian
 * prediction while the server has it on but its config is wrong. Later
 * versions scan without the prediction instead (see ObsidianRiskErrorPayload)
 * and no longer send it; the client still handles it for 2.3.0 servers.
 *
 * @param scanId the scan request (ScanStartPayload) this belongs to
 * @param reason what is wrong, for the player's game to show in the player's language
 */
public record ScanRefusedPayload(int scanId, TranslatableMessage reason) implements CustomPacketPayload {

	public static final Type<ScanRefusedPayload> TYPE = new Type<>(PeriScan.id("scan_refused"));

	public static final StreamCodec<FriendlyByteBuf, ScanRefusedPayload> CODEC =
			StreamCodec.ofMember(ScanRefusedPayload::write, ScanRefusedPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		TranslatableMessage.CODEC.encode(buf, reason);
	}

	private static ScanRefusedPayload read(FriendlyByteBuf buf) {
		return new ScanRefusedPayload(buf.readVarInt(), TranslatableMessage.CODEC.decode(buf));
	}

	@Override
	public Type<ScanRefusedPayload> type() {
		return TYPE;
	}
}
