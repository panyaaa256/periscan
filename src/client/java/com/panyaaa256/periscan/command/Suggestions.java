package com.panyaaa256.periscan.command;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.panyaaa256.periscan.compat.ChunkPosCompat;
import com.panyaaa256.periscan.network.ServerProfiles;
import com.panyaaa256.periscan.persist.ProfileStore;
import com.panyaaa256.periscan.schematic.SchematicProfileStore;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import java.util.Collection;
import java.util.function.Supplier;

/** The completions of the /peri command's arguments. */
final class Suggestions {
	private Suggestions() {
	}

	/** The chunk the player is standing in. */
	static final SuggestionProvider<FabricClientCommandSource> CHUNK_X = (ctx, builder) -> {
		if (ctx.getSource().getPlayer() != null) {
			builder.suggest(ChunkPosCompat.chunkX(ctx.getSource().getPlayer().chunkPosition()));
		}
		return builder.buildFuture();
	};
	static final SuggestionProvider<FabricClientCommandSource> CHUNK_Z = (ctx, builder) -> {
		if (ctx.getSource().getPlayer() != null) {
			builder.suggest(ChunkPosCompat.chunkZ(ctx.getSource().getPlayer().chunkPosition()));
		}
		return builder.buildFuture();
	};
	static final SuggestionProvider<FabricClientCommandSource> PROFILE =
			names(() -> ProfileStore.profiles().keySet());
	static final SuggestionProvider<FabricClientCommandSource> SERVER_PROFILE = names(ServerProfiles::knownNames);
	static final SuggestionProvider<FabricClientCommandSource> SCHEMATIC_PROFILE =
			names(() -> SchematicProfileStore.names(SchematicProfileStore.root()));

	/** The names that start with what is typed, asked for at each completion. */
	private static SuggestionProvider<FabricClientCommandSource> names(Supplier<? extends Collection<String>> names) {
		return (ctx, builder) -> {
			for (String name : names.get()) {
				if (name.startsWith(builder.getRemaining())) {
					builder.suggest(name);
				}
			}
			return builder.buildFuture();
		};
	}
}
