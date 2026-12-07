package com.regmd;

import com.regmd.admin.AdminCommands;
import com.regmd.admin.AdminManager;
import com.regmd.anticheat.AntiCheatCommands;
import com.regmd.anticheat.AntiCheatManager;
import com.regmd.anticheat.CheckManager;
import com.regmd.auth.AuthCommands;
import com.regmd.auth.AuthManager;
import com.regmd.network.AdminActionPayload;
import com.regmd.network.AdminDashboardPayload;
import com.regmd.network.AdminModInspectPayload;
import com.regmd.network.AuthPromptPayload;
import com.regmd.network.AuthSuccessPayload;
import com.regmd.network.AutoLoginPayload;
import com.regmd.network.CheckNoticePayload;
import com.regmd.network.EncryptedHelloPayload;
import com.regmd.network.ModListChunkPayload;
import com.regmd.network.ModListRequestPayload;
import com.regmd.network.ProfileSyncPayload;
import com.regmd.network.ServerStatsSyncPayload;
import com.regmd.network.SuspiciousChunkPayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Main mod entrypoint for RegMD authentication.
 */
public class RegMdMod implements ModInitializer {
    public static final String MOD_ID = "regmd";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(AuthPromptPayload.TYPE, AuthPromptPayload.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(AuthSuccessPayload.TYPE, AuthSuccessPayload.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ModListRequestPayload.TYPE, ModListRequestPayload.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ProfileSyncPayload.TYPE, ProfileSyncPayload.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(ServerStatsSyncPayload.TYPE, ServerStatsSyncPayload.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(AdminDashboardPayload.TYPE, AdminDashboardPayload.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(AdminModInspectPayload.TYPE, AdminModInspectPayload.STREAM_CODEC);
        PayloadTypeRegistry.playS2C().register(CheckNoticePayload.TYPE, CheckNoticePayload.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(AutoLoginPayload.TYPE, AutoLoginPayload.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(EncryptedHelloPayload.TYPE, EncryptedHelloPayload.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(ModListChunkPayload.TYPE, ModListChunkPayload.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(SuspiciousChunkPayload.TYPE, SuspiciousChunkPayload.STREAM_CODEC);
        PayloadTypeRegistry.playC2S().register(AdminActionPayload.TYPE, AdminActionPayload.STREAM_CODEC);

        ServerPlayNetworking.registerGlobalReceiver(SuspiciousChunkPayload.TYPE, (payload, context) ->
                context.server().execute(() ->
                        AntiCheatManager.getInstance().onSuspiciousChunk(context.server(), context.player(), payload)));

        ServerPlayNetworking.registerGlobalReceiver(AdminActionPayload.TYPE, (payload, context) ->
                context.server().execute(() ->
                        AdminManager.getInstance().handleAdminAction(context.server(), context.player(), payload)));

        ServerPlayNetworking.registerGlobalReceiver(EncryptedHelloPayload.TYPE, (payload, context) ->
                context.server().execute(() ->
                        AuthManager.getInstance().onEncryptedHello(context.server(), context.player(), payload)));

        ServerPlayNetworking.registerGlobalReceiver(AutoLoginPayload.TYPE, (payload, context) ->
                context.server().execute(() ->
                        AuthManager.getInstance().onEncryptedAutoLogin(context.player(), payload)));

        ServerPlayNetworking.registerGlobalReceiver(ModListChunkPayload.TYPE, (payload, context) ->
                context.server().execute(() ->
                        AntiCheatManager.getInstance().onModListChunk(context.server(), context.player(), payload)));

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            AuthCommands.register(dispatcher);
            AntiCheatCommands.register(dispatcher);
            AdminCommands.register(dispatcher);
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            AuthManager.getInstance().onPlayerJoin(handler.getPlayer());
            AdminManager.getInstance().onPlayerJoin(server, handler.getPlayer());
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            CheckManager.getInstance().onPlayerDisconnect(server, handler.getPlayer());
            AuthManager.getInstance().onPlayerDisconnect(handler.getPlayer());
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            AuthManager.getInstance().tick(server);
            AdminManager.getInstance().tick(server);
            CheckManager.getInstance().tick(server);
        });

        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity instanceof ServerPlayer player) {
                if (!AuthManager.getInstance().isAuthenticated(player.getUUID())
                        || AdminManager.getInstance().isVanished(player.getUUID())) {
                    return false;
                }
            }
            if (source.getEntity() instanceof ServerPlayer attacker && !AuthManager.getInstance().isAuthenticated(attacker.getUUID())) {
                return false;
            }
            return true;
        });

        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            if (!AuthManager.getInstance().isAuthenticated(sender.getUUID())) {
                return false;
            }
            return AdminManager.getInstance().handleChatMessage(
                    sender.level().getServer(),
                    sender,
                    message.signedContent()
            );
        });

        PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) ->
                world.isClientSide() || AuthManager.getInstance().isAuthenticated(player.getUUID()));

        UseBlockCallback.EVENT.register((player, world, hand, hitResult) ->
                (world.isClientSide() || AuthManager.getInstance().isAuthenticated(player.getUUID()))
                        ? InteractionResult.PASS : InteractionResult.FAIL);

        UseItemCallback.EVENT.register((player, world, hand) ->
                (world.isClientSide() || AuthManager.getInstance().isAuthenticated(player.getUUID()))
                        ? InteractionResult.PASS : InteractionResult.FAIL);

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hitResult) ->
                (world.isClientSide() || AuthManager.getInstance().isAuthenticated(player.getUUID()))
                        ? InteractionResult.PASS : InteractionResult.FAIL);

        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) ->
                (world.isClientSide() || AuthManager.getInstance().isAuthenticated(player.getUUID()))
                        ? InteractionResult.PASS : InteractionResult.FAIL);
    }
}
