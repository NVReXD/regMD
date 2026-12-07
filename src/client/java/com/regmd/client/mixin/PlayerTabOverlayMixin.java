package com.regmd.client.mixin;

import com.regmd.client.ClientProfileCache;
import com.regmd.network.ProfileSyncPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Enhances the Tab overlay with cached prefixes, nick colors, per-player ping,
 * vanished Tab filtering, and cached server TPS/MSPT footer.
 */
@Mixin(PlayerTabOverlay.class)
public abstract class PlayerTabOverlayMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    public abstract void setFooter(Component footer);

    @Unique
    private Component regmd$lastAppliedFooter = null;

    @Inject(method = "getPlayerInfos", at = @At("RETURN"), cancellable = true)
    private void regmd$filterVanishedTabEntries(CallbackInfoReturnable<List<PlayerInfo>> cir) {
        UUID selfId = this.minecraft.player != null ? this.minecraft.player.getUUID() : null;
        List<PlayerInfo> original = cir.getReturnValue();
        List<PlayerInfo> filtered = null;
        for (int i = 0; i < original.size(); i++) {
            PlayerInfo info = original.get(i);
            UUID id = info.getProfile().id();
            if (selfId != null && selfId.equals(id)) {
                continue;
            }
            ProfileSyncPayload.Entry prof = ClientProfileCache.getProfile(id);
            if (prof != null && prof.vanished() && prof.hideInTab()) {
                if (filtered == null) {
                    filtered = new ArrayList<>(original.subList(0, i));
                }
            } else if (filtered != null) {
                filtered.add(info);
            }
        }
        if (filtered != null) {
            cir.setReturnValue(filtered);
        }
    }

    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void regmd$enhanceTabEntry(PlayerInfo info, CallbackInfoReturnable<Component> cir) {
        ClientProfileCache.CachedProfile cached = ClientProfileCache.getCached(info.getProfile().id());
        MutableComponent base;
        if (cached != null && cached.hasCustomDisplay) {
            Component custom = cached.getFormattedName(info.getProfile().name());
            PlayerTeam team = info.getTeam();
            if (team != null && !team.getPlayerPrefix().getString().isEmpty()) {
                base = Component.empty().append(team.getPlayerPrefix()).append(custom);
            } else {
                base = custom.copy();
            }
        } else {
            base = cir.getReturnValue().copy();
        }

        int latency = info.getLatency();
        ChatFormatting pingColor = latency < 60
                ? ChatFormatting.GREEN
                : (latency < 150 ? ChatFormatting.YELLOW : ChatFormatting.RED);

        base.append(Component.literal(" [").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(latency + "ms").withStyle(pingColor))
                .append(Component.literal("]").withStyle(ChatFormatting.DARK_GRAY));

        cir.setReturnValue(base);
    }

    @Inject(method = "render", at = @At("HEAD"))
    private void regmd$updateStatsFooter(GuiGraphics graphics, int width, Scoreboard scoreboard, Objective objective, CallbackInfo ci) {
        if (!ClientProfileCache.hasStats()) {
            return;
        }
        int selfPing = 0;
        if (this.minecraft.getConnection() != null && this.minecraft.player != null) {
            PlayerInfo selfInfo = this.minecraft.getConnection().getPlayerInfo(this.minecraft.player.getUUID());
            if (selfInfo != null) {
                selfPing = selfInfo.getLatency();
            }
        }
        Component footer = ClientProfileCache.getOrBuildFooter(selfPing);
        if (footer != regmd$lastAppliedFooter) {
            regmd$lastAppliedFooter = footer;
            this.setFooter(footer);
        }
    }
}
