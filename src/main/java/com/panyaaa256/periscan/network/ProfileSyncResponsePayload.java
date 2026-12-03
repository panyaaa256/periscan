package com.panyaaa256.periscan.network;

import com.panyaaa256.periscan.PeriScan;
import com.panyaaa256.periscan.persist.PeriProfile;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Server to client: the answer to a {@link ProfileSyncRequestPayload}.
 *
 * @param requestId the request answered
 * @param status    how it went
 * @param profiles  LIST: every server profile. DOWNLOAD: the profile asked
 *                  for. Empty otherwise, and when the status is not OK.
 */
public record ProfileSyncResponsePayload(int requestId, Status status, List<Entry> profiles)
		implements CustomPacketPayload {

	public enum Status {
		OK,
		/** The player's permission level is below the server's setting. */
		DENIED,
		/** ADD: the server already has a profile of that name. */
		EXISTS,
		/** DOWNLOAD: the server has no profile of that name. */
		NOT_FOUND,
		/** ADD: the name, dimension or size is not one the server takes. */
		INVALID,
		/** ADD: the server holds the most profiles its config allows. */
		FULL,
		/** ADD: added, but it could not be written to the world folder. */
		SAVE_FAILED
	}

	/** A server profile with what the server adds to it. */
	public record Entry(PeriProfile profile, boolean watch, String schematic) {
	}

	public static final Type<ProfileSyncResponsePayload> TYPE = new Type<>(PeriScan.id("profile_sync_response"));

	public static final StreamCodec<FriendlyByteBuf, ProfileSyncResponsePayload> CODEC =
			StreamCodec.ofMember(ProfileSyncResponsePayload::write, ProfileSyncResponsePayload::read);

	public static ProfileSyncResponsePayload of(int requestId, Status status) {
		return new ProfileSyncResponsePayload(requestId, status, List.of());
	}

	private void write(FriendlyByteBuf buf) {
		buf.writeVarInt(requestId);
		buf.writeEnum(status);
		buf.writeVarInt(profiles.size());
		for (Entry entry : profiles) {
			ProfileCodec.write(buf, entry.profile());
			buf.writeBoolean(entry.watch());
			buf.writeUtf(entry.schematic() == null ? "" : entry.schematic(), ProfileCodec.MAX_NAME_LENGTH);
		}
	}

	private static ProfileSyncResponsePayload read(FriendlyByteBuf buf) {
		int requestId = buf.readVarInt();
		Status status = buf.readEnum(Status.class);
		int count = buf.readVarInt();
		List<Entry> profiles = new ArrayList<>(Math.min(count, 1024));
		for (int i = 0; i < count; i++) {
			PeriProfile profile = ProfileCodec.read(buf);
			boolean watch = buf.readBoolean();
			String schematic = buf.readUtf(ProfileCodec.MAX_NAME_LENGTH);
			profiles.add(new Entry(profile, watch, schematic.isEmpty() ? null : schematic));
		}
		return new ProfileSyncResponsePayload(requestId, status, List.copyOf(profiles));
	}

	@Override
	public Type<ProfileSyncResponsePayload> type() {
		return TYPE;
	}
}
