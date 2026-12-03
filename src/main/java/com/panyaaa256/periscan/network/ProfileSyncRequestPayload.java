package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.persist.PeriProfile;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Client to server: a request about the profiles the server keeps. The server
 * answers each one with a {@link ProfileSyncResponsePayload} of the same
 * requestId.
 *
 * @param kind    what is asked
 * @param name    the profile to download (DOWNLOAD); empty otherwise
 * @param profile the profile to add (ADD); null otherwise
 */
public record ProfileSyncRequestPayload(int requestId, Kind kind, String name, PeriProfile profile)
		implements CustomPacketPayload {

	public enum Kind {
		/** All the server's profiles. */
		LIST,
		/** Add the profile to the server, unwatched. */
		ADD,
		/** The named profile, to add it on the client. */
		DOWNLOAD
	}

	public static final Type<ProfileSyncRequestPayload> TYPE = new Type<>(PeriScan.id("profile_sync_request"));

	public static final StreamCodec<FriendlyByteBuf, ProfileSyncRequestPayload> CODEC =
			StreamCodec.ofMember(ProfileSyncRequestPayload::write, ProfileSyncRequestPayload::read);

	public static ProfileSyncRequestPayload list(int requestId) {
		return new ProfileSyncRequestPayload(requestId, Kind.LIST, "", null);
	}

	public static ProfileSyncRequestPayload add(int requestId, PeriProfile profile) {
		return new ProfileSyncRequestPayload(requestId, Kind.ADD, profile.name(), profile);
	}

	public static ProfileSyncRequestPayload download(int requestId, String name) {
		return new ProfileSyncRequestPayload(requestId, Kind.DOWNLOAD, name, null);
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(requestId);
		buf.writeEnum(kind);
		buf.writeUtf(name, ProfileCodec.MAX_NAME_LENGTH);
		buf.writeBoolean(profile != null);
		if (profile != null) {
			ProfileCodec.write(buf, profile);
		}
	}

	private static ProfileSyncRequestPayload read(FriendlyByteBuf buf) {
		int requestId = buf.readVarInt();
		Kind kind = buf.readEnum(Kind.class);
		String name = buf.readUtf(ProfileCodec.MAX_NAME_LENGTH);
		PeriProfile profile = buf.readBoolean() ? ProfileCodec.read(buf) : null;
		return new ProfileSyncRequestPayload(requestId, kind, name, profile);
	}

	@Override
	public Type<ProfileSyncRequestPayload> type() {
		return TYPE;
	}
}
