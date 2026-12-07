package com.regmd.mixin;

import com.regmd.admin.AdminManager;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents vanished OP players from being tracked or sent to non-OP clients (blocks ESP/radar).
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public class TrackedEntityMixin {
    @Shadow
    @Final
    Entity entity;

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void regmd$hideVanishedFromNonOps(ServerPlayer viewer, CallbackInfo ci) {
        if (this.entity instanceof ServerPlayer target
                && !target.getUUID().equals(viewer.getUUID())
                && AdminManager.getInstance().isVanished(target.getUUID())
                && !AdminManager.canSeeVanished(viewer)) {
            ci.cancel();
        }
    }
}
