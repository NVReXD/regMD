package com.regmd.client.mixin;

import com.regmd.client.ClientProfileCache;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies cached prefix and nick color to player nameplates on the client with zero per-frame allocations.
 */
@Mixin(Player.class)
public class PlayerDisplayNameMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void regmd$applyPrefixAndColor(CallbackInfoReturnable<Component> cir) {
        Player player = (Player) (Object) this;
        ClientProfileCache.CachedProfile cached = ClientProfileCache.getCached(player.getUUID());
        if (cached == null || !cached.hasCustomDisplay) {
            return;
        }
        Component formatted = cached.getFormattedName(player.getGameProfile().name());
        if (player.getTeam() instanceof PlayerTeam team && !team.getPlayerPrefix().getString().isEmpty()) {
            cir.setReturnValue(Component.empty().append(team.getPlayerPrefix()).append(formatted));
        } else {
            cir.setReturnValue(formatted);
        }
    }
}
