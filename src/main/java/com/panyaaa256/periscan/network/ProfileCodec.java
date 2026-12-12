package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.persist.PeriProfile;
import net.minecraft.network.FriendlyByteBuf;

/** A {@link PeriProfile} on the wire, for the profile sync payloads. */
final class ProfileCodec {
	/** Longest profile, schematic or dimension name sent. */
	static final int MAX_NAME_LENGTH = 256;

	private ProfileCodec() {
	}

	static void write(FriendlyByteBuf buf, PeriProfile profile) {
		buf.writeUtf(profile.name(), MAX_NAME_LENGTH);
		buf.writeVarInt(profile.minX());
		buf.writeVarInt(profile.minZ());
		buf.writeVarInt(profile.maxX());
		buf.writeVarInt(profile.maxZ());
		buf.writeUtf(profile.dimension(), MAX_NAME_LENGTH);
		buf.writeUtf(profile.createdAt() == null ? "" : profile.createdAt(), MAX_NAME_LENGTH);
	}

	static PeriProfile read(FriendlyByteBuf buf) {
		return new PeriProfile(buf.readUtf(MAX_NAME_LENGTH), buf.readVarInt(), buf.readVarInt(),
				buf.readVarInt(), buf.readVarInt(), buf.readUtf(MAX_NAME_LENGTH), buf.readUtf(MAX_NAME_LENGTH));
	}
}
