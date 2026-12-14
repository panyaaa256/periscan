package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server to client, while the connection is configured: the version of the
 * play payloads the server's PeriScan speaks. The client only sends its play
 * payloads to a server of its own version, so neither side receives payloads
 * written another way, which it could not read (a payload that cannot be read
 * ends the connection).
 *
 * @param version the server's {@link #VERSION}
 */
public record ProtocolPayload(int version) implements CustomPacketPayload {
	/**
	 * Version of the play payloads. Raise it in a release whenever a payload is
	 * written another way, or one either side relies on is added or removed.
	 */
	public static final int VERSION = 1;

	public static final Type<ProtocolPayload> TYPE = new Type<>(PeriScan.id("protocol"));

	public static final StreamCodec<FriendlyByteBuf, ProtocolPayload> CODEC =
			ByteBufCodecs.VAR_INT.map(ProtocolPayload::new, ProtocolPayload::version).cast();

	@Override
	public Type<ProtocolPayload> type() {
		return TYPE;
	}
}
