package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.OptionalInt;

/**
 * Server to client, about once a second while the server works out an area of
 * the scan's obsidian prediction. Only sent to a client that knows it; any
 * other gets the prediction all the same, without being told it is being
 * worked out.
 *
 * @param scanId the scan request (ScanStartPayload) this belongs to
 * @param passY  the Y of the highest layer of the pass being worked out;
 *               empty while the area's chunks are being loaded or the
 *               solver has not taken the area yet
 */
public record ObsidianRiskProgressPayload(int scanId, OptionalInt passY) implements CustomPacketPayload {

	public static final Type<ObsidianRiskProgressPayload> TYPE = new Type<>(PeriScan.id("obsidian_risk_progress"));

	public static final StreamCodec<FriendlyByteBuf, ObsidianRiskProgressPayload> CODEC =
			StreamCodec.ofMember(ObsidianRiskProgressPayload::write, ObsidianRiskProgressPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		buf.writeBoolean(passY.isPresent());
		if (passY.isPresent()) {
			buf.writeInt(passY.getAsInt());
		}
	}

	private static ObsidianRiskProgressPayload read(FriendlyByteBuf buf) {
		int scanId = buf.readVarInt();
		return new ObsidianRiskProgressPayload(scanId, buf.readBoolean() ? OptionalInt.of(buf.readInt()) : OptionalInt.empty());
	}

	@Override
	public Type<ObsidianRiskProgressPayload> type() {
		return TYPE;
	}
}
