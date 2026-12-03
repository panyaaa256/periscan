package com.panyaaa256.periscan.server.mixin;

import com.panyaaa256.periscan.server.hook.WatchManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Reports TNT being primed to the watching. addFreshEntity is where every
 * newly made entity enters a level (TNT lit by fire, redstone, explosions,
 * dispensers, /summon), unlike the PrimedTnt constructor, which also runs for
 * TNT loaded with a chunk and before the position is set. Entities loaded
 * from a save do not pass here.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
	@Inject(method = "addFreshEntity", at = @At("HEAD"))
	private void periscan$onAddFreshEntity(Entity entity, CallbackInfoReturnable<Boolean> cir) {
		if (entity instanceof PrimedTnt) {
			WatchManager.onTntPrimed((ServerLevel) (Object) this, entity.getX(), entity.getZ());
		}
	}
}
