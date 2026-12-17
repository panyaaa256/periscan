package com.panyaaa256.periscan.server.mixin;

import com.panyaaa256.periscan.server.ServerScanManager;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * When the server cannot load a chunk from the save, it logs why here and goes
 * on with an empty chunk, which looks like one never generated. This tells the
 * scans reading the chunk (see ChunkReader) that it was unreadable instead.
 *
 * <p>It also keeps an empty server from pausing while the shared scans have
 * not been done once (see ServerScanManager#keepsServerAwake).
 */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
	@Shadow
	private int emptyTicks;

	/** Counts the server as empty from the time the shared scans are done, as it pauses then. */
	@Inject(method = "tickServer", at = @At("HEAD"))
	private void periscan$keepAwakeForSharedScans(BooleanSupplier hasTimeLeft, CallbackInfo ci) {
		if (emptyTicks > 0 && ServerScanManager.keepsServerAwake()) {
			emptyTicks = 0;
		}
	}

	@Inject(method = "reportChunkLoadFailure", at = @At("HEAD"))
	private void periscan$onChunkLoadFailure(Throwable error, RegionStorageInfo storage, ChunkPos pos, CallbackInfo ci) {
		ServerScanManager.onChunkLoadFailure((MinecraftServer) (Object) this, storage, pos);
	}
}
