package com.gzx.maidmining.mixin;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.SchedulePos;
import com.gzx.maidmining.ai.MineBehavior;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在 TLM 检查越界前恢复工作半径，不改写睡眠和休息坐标。 */
@Mixin(value = SchedulePos.class, remap = false)
abstract class SchedulePosMixin {
    @Inject(method = "restrictTo(Lcom/github/tartaricacid/touhoulittlemaid/entity/passive/EntityMaid;)V",
            at = @At("RETURN"), require = 0)
    private void maidmining$workRange(EntityMaid maid, CallbackInfo ci) {
        MineBehavior.restoreWorkRange(maid);
    }
}
