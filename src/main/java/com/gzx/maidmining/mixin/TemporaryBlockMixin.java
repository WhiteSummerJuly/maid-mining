package com.gzx.maidmining.mixin;

import com.gzx.maidmining.ai.PlacedTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
abstract class TemporaryBlockMixin {
    @Inject(method = "onBlockStateChange", at = @At("HEAD"))
    private void maidmining$forgetReplacedBlock(BlockPos pos, BlockState before, BlockState after, CallbackInfo ci) {
        if (before != after) PlacedTracker.changed((ServerLevel)(Object)this, pos);
    }
}
