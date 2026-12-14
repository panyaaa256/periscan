package com.panyaaa256.periscan.network;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Arrays;
import java.util.List;

/**
 * A message for a player, as a translation key of PeriScan's lang files and
 * its arguments: the server sends it, and the player's game shows it in the
 * player's language. Only a client of the server's version is sent one (see
 * ProtocolPayload), so it has the key.
 *
 * @param key  the translation key
 * @param args the arguments the key's text takes, in order
 */
public record TranslatableMessage(String key, List<String> args) {
	private static final int MAX_KEY_LENGTH = 256;
	private static final int MAX_ARG_LENGTH = 1024;
	private static final int MAX_ARGS = 16;

	public static final StreamCodec<FriendlyByteBuf, TranslatableMessage> CODEC = StreamCodec.composite(
			ByteBufCodecs.stringUtf8(MAX_KEY_LENGTH), TranslatableMessage::key,
			ByteBufCodecs.stringUtf8(MAX_ARG_LENGTH).apply(ByteBufCodecs.list(MAX_ARGS)), TranslatableMessage::args,
			TranslatableMessage::new);

	public TranslatableMessage {
		args = List.copyOf(args);
	}

	/** The message with the key, and the arguments as text. */
	public static TranslatableMessage of(String key, Object... args) {
		return new TranslatableMessage(key, Arrays.stream(args).map(String::valueOf).toList());
	}
}
