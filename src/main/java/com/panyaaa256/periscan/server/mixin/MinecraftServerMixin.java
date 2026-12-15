package com.panyaaa256.periscan.server.mixin;

import com.panyaaa256.periscan.server.ServerScanManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * When the server cannot load a chunk from the save, it logs why here and goes
 * on with an empty chunk, which looks like one never generated. This tells the
 * scans reading the chunk (see ChunkReader) that it was unreadable instead.
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
	@Inject(method = "reportChunkLoadFailure", at = @At("HEAD"))
	private void periscan$onChunkLoadFailure(Throwable error, RegionStorageInfo storage, ChunkPos pos, CallbackInfo ci) {
		ServerScanManager.onChunkLoadFailure((MinecraftServer) (Object) this, storage, pos);
	}
}
