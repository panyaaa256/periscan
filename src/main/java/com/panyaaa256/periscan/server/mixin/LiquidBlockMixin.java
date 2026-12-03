package com.panyaaa256.periscan.server.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.panyaaa256.periscan.server.hook.WatchManager;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Reports obsidian formed from lava and water to the watching. A lava source
 * only turns to obsidian in LiquidBlock#shouldSpreadLiquid (when lava is
 * placed or a neighbor changes), so this catches exactly that: not obsidian
 * placed by players or moved by pistons, nor the cobblestone, stone and
 * basalt lava also makes.
 */
@Mixin(LiquidBlock.class)
public abstract class LiquidBlockMixin {
	@WrapOperation(method = "shouldSpreadLiquid", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	private boolean periscan$onSetBlock(Level level, BlockPos pos, BlockState state, Operation<Boolean> original) {
		boolean changed = original.call(level, pos, state);
		if (changed && level instanceof ServerLevel serverLevel && state.is(Blocks.OBSIDIAN)) {
			WatchManager.onObsidianFormed(serverLevel, pos.immutable());
		}
		return changed;
	}
}
