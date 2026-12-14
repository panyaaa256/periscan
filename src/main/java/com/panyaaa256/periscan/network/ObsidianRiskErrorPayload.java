package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client, when a scan starts: the scan asks for the obsidian
 * prediction while the server has it on but its config is wrong, so the server
 * scans without it. Only sent to a client that knows it; any other gets the
 * scan without the prediction all the same (see ScanFinishedPayload#obsidianRisk).
 *
 * @param scanId the scan request (ScanStartPayload) this belongs to
 * @param reason what is wrong, for the player's game to show in the player's language
 */
public record ObsidianRiskErrorPayload(int scanId, TranslatableMessage reason) implements CustomPacketPayload {

	public static final Type<ObsidianRiskErrorPayload> TYPE = new Type<>(PeriScan.id("obsidian_risk_error"));

	public static final StreamCodec<FriendlyByteBuf, ObsidianRiskErrorPayload> CODEC =
			StreamCodec.ofMember(ObsidianRiskErrorPayload::write, ObsidianRiskErrorPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		TranslatableMessage.CODEC.encode(buf, reason);
	}

	private static ObsidianRiskErrorPayload read(FriendlyByteBuf buf) {
		return new ObsidianRiskErrorPayload(buf.readVarInt(), TranslatableMessage.CODEC.decode(buf));
	}

	@Override
	public Type<ObsidianRiskErrorPayload> type() {
		return TYPE;
	}
}
