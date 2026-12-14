package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client: the server did not start the scan, and nothing of it
 * follows. Sent when the scan asks for the obsidian prediction while the
 * server has it on but its config is wrong.
 *
 * @param scanId the scan request (ScanStartPayload) this belongs to
 * @param reason what is wrong, as the server's log says it (English)
 */
public record ScanRefusedPayload(int scanId, String reason) implements CustomPacketPayload {
	private static final int MAX_REASON_LENGTH = 1024;

	public static final Type<ScanRefusedPayload> TYPE = new Type<>(PeriScan.id("scan_refused"));

	public static final StreamCodec<FriendlyByteBuf, ScanRefusedPayload> CODEC =
			StreamCodec.ofMember(ScanRefusedPayload::write, ScanRefusedPayload::read);

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(scanId);
		buf.writeUtf(reason, MAX_REASON_LENGTH);
	}

	private static ScanRefusedPayload read(FriendlyByteBuf buf) {
		return new ScanRefusedPayload(buf.readVarInt(), buf.readUtf(MAX_REASON_LENGTH));
	}

	@Override
	public Type<ScanRefusedPayload> type() {
		return TYPE;
	}
}
