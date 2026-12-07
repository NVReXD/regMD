package com.regmd.client;

import com.regmd.RegMdMod;
import com.regmd.crypto.PacketCrypto;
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
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import javax.crypto.SecretKey;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Client entrypoint handling X25519 + AES-256-GCM encrypted handshake,
 * auto-login, /regmd client commands, and anti-cheat mod/class reporting.
 */
public class RegMdClient implements ClientModInitializer {
    private static volatile String pendingSubmittedPassword = null;
    private static volatile SecretKey sessionKey = null;

    @Override
    public void onInitializeClient() {
        ClientAuthConfig.getInstance();

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                ClientAuthCommands.register(dispatcher));

        ClientSendMessageEvents.COMMAND.register(command -> {
            String trimmed = command.trim();
            String password = extractAuthPassword(trimmed);
            if (password != null) {
                pendingSubmittedPassword = password;
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(AuthPromptPayload.TYPE, (payload, context) -> {
            KeyPair clientKeys = PacketCrypto.generateKeyPair();
            SecretKey aesKey = PacketCrypto.deriveSessionKey(
                    clientKeys.getPrivate(),
                    payload.serverPublicKey(),
                    payload.challenge()
            );
            sessionKey = aesKey;

            CompletableFuture.runAsync(() -> {
                String hwid = ClientHwidProvider.getHwid();
                List<String> findings = ClientAntiCheat.scanSuspiciousClasses();

                byte[] plainHello;
                try {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    DataOutputStream out = new DataOutputStream(baos);
                    out.writeInt(payload.challenge().length);
                    out.write(payload.challenge());
                    out.writeUTF(hwid != null ? hwid : "");
                    out.writeInt(0);
                    out.flush();
                    plainHello = baos.toByteArray();
                } catch (Exception e) {
                    return;
                }

                byte[] encryptedHello = PacketCrypto.encrypt(aesKey, plainHello);
                byte[] clientPub = clientKeys.getPublic().getEncoded();

                List<byte[]> suspiciousChunks = new java.util.ArrayList<>();
                String batchId = java.util.UUID.randomUUID().toString().substring(0, 8);
                int chunkSize = 80;
                int totalChunks = findings.isEmpty() ? 0 : (findings.size() + chunkSize - 1) / chunkSize;
                for (int i = 0; i < totalChunks; i++) {
                    int from = i * chunkSize;
                    int to = Math.min(findings.size(), from + chunkSize);
                    List<String> slice = findings.subList(from, to);
                    try {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        DataOutputStream out = new DataOutputStream(baos);
                        out.writeInt(slice.size());
                        for (String f : slice) {
                            out.writeUTF(f.length() > 250 ? f.substring(0, 250) : f);
                        }
                        out.flush();
                        suspiciousChunks.add(PacketCrypto.encrypt(aesKey, baos.toByteArray()));
                    } catch (Exception ignored) {
                    }
                }

                context.client().execute(() -> {
                    if (ClientPlayNetworking.canSend(EncryptedHelloPayload.TYPE)) {
                        ClientPlayNetworking.send(new EncryptedHelloPayload(clientPub, encryptedHello));
                    }
                    if (!suspiciousChunks.isEmpty() && ClientPlayNetworking.canSend(SuspiciousChunkPayload.TYPE)) {
                        for (int i = 0; i < suspiciousChunks.size(); i++) {
                            ClientPlayNetworking.send(new SuspiciousChunkPayload(
                                    batchId, i, suspiciousChunks.size(), suspiciousChunks.get(i)
                            ));
                        }
                    }
                    if (!payload.registered()) {
                        return;
                    }
                    ClientAuthConfig config = ClientAuthConfig.getInstance();
                    if (!config.isAutoAuthEnabled()) {
                        return;
                    }
                    Minecraft client = context.client();
                    String key = ClientAuthConfig.resolveCurrentServerKey(client);
                    String saved = config.getPassword(key);
                    if (saved != null && !saved.isEmpty() && ClientPlayNetworking.canSend(AutoLoginPayload.TYPE)) {
                        byte[] encryptedPass = PacketCrypto.encrypt(aesKey, saved.getBytes(StandardCharsets.UTF_8));
                        ClientPlayNetworking.send(new AutoLoginPayload(encryptedPass));
                    }
                });
            });
        });

        ClientPlayNetworking.registerGlobalReceiver(ModListRequestPayload.TYPE, (payload, context) ->
                CompletableFuture.supplyAsync(ClientAntiCheat::collectMods)
                        .whenComplete((mods, err) -> {
                            if (err != null) {
                                com.regmd.RegMdMod.LOGGER.error("[RegMD-AC] Failed to collect mods", err);
                                return;
                            }
                            SecretKey aesKey = sessionKey;
                            if (aesKey == null || mods == null) {
                                return;
                            }
                            int chunkSize = 10;
                            int totalChunks = Math.max(1, (mods.size() + chunkSize - 1) / chunkSize);
                            List<byte[]> encryptedChunks = new java.util.ArrayList<>(totalChunks);

                            for (int i = 0; i < totalChunks; i++) {
                                int from = i * chunkSize;
                                int to = Math.min(mods.size(), from + chunkSize);
                                List<ModListChunkPayload.ModEntry> slice = from < to ? mods.subList(from, to) : List.of();
                                try {
                                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                                    DataOutputStream out = new DataOutputStream(baos);
                                    out.writeInt(slice.size());
                                    for (ModListChunkPayload.ModEntry entry : slice) {
                                        out.writeUTF(entry.modId() != null ? entry.modId() : "");
                                        out.writeUTF(entry.modName() != null ? entry.modName() : "");
                                        out.writeUTF(entry.version() != null ? entry.version() : "");
                                        out.writeUTF(entry.fileName() != null ? entry.fileName() : "");
                                        out.writeUTF(entry.sha256() != null ? entry.sha256() : "");
                                    }
                                    out.flush();
                                    encryptedChunks.add(PacketCrypto.encrypt(aesKey, baos.toByteArray()));
                                } catch (Exception e) {
                                    com.regmd.RegMdMod.LOGGER.error("[RegMD-AC] Failed to serialize/encrypt mod chunk", e);
                                    return;
                                }
                            }

                            context.client().execute(() -> {
                                if (!ClientPlayNetworking.canSend(ModListChunkPayload.TYPE)) {
                                    return;
                                }
                                for (int i = 0; i < encryptedChunks.size(); i++) {
                                    ClientPlayNetworking.send(new ModListChunkPayload(
                                            payload.requestId(), i, totalChunks, encryptedChunks.get(i)
                                    ));
                                }
                            });

                            sendSuspiciousChunks(context.client(), aesKey, ClientAntiCheat.scanSuspiciousClasses());
                        }));

        ClientPlayNetworking.registerGlobalReceiver(AuthSuccessPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    String password = pendingSubmittedPassword;
                    pendingSubmittedPassword = null;
                    if (password != null && !password.isEmpty()) {
                        ClientAuthConfig config = ClientAuthConfig.getInstance();
                        if (config.isAutoAuthEnabled()) {
                            String key = ClientAuthConfig.resolveCurrentServerKey(context.client());
                            config.setPassword(key, password);
                        }
                    }
                }));

        ClientPlayNetworking.registerGlobalReceiver(ProfileSyncPayload.TYPE, (payload, context) ->
                context.client().execute(() -> ClientProfileCache.updateProfiles(payload)));

        ClientPlayNetworking.registerGlobalReceiver(ServerStatsSyncPayload.TYPE, (payload, context) ->
                context.client().execute(() -> ClientProfileCache.updateStats(payload.tps(), payload.mspt())));

        ClientPlayNetworking.registerGlobalReceiver(AdminDashboardPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    Minecraft client = context.client();
                    if (client.screen instanceof AdminDashboardScreen screen) {
                        screen.updateData(payload);
                    } else {
                        client.setScreen(new AdminDashboardScreen(payload));
                    }
                }));

        ClientPlayNetworking.registerGlobalReceiver(AdminModInspectPayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    Minecraft client = context.client();
                    if (client.screen instanceof AdminDashboardScreen screen) {
                        screen.openInspector(payload);
                    }
                }));

        ClientPlayNetworking.registerGlobalReceiver(CheckNoticePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    CheckHudOverlay.setState(
                            payload.active(),
                            payload.moderatorName(),
                            payload.details(),
                            payload.discordUrl(),
                            payload.remainingSeconds(),
                            payload.isModerator()
                    );
                    Minecraft client = context.client();
                    if (payload.active() && !payload.isModerator()) {
                        client.setScreen(new CheckNoticeScreen(
                                payload.moderatorName(),
                                payload.details(),
                                payload.discordUrl(),
                                payload.remainingSeconds()
                        ));
                    } else if (!payload.active() && client.screen instanceof CheckNoticeScreen) {
                        client.setScreen(null);
                    }
                }));

        HudElementRegistry.attachElementBefore(
                VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "check_overlay"),
                CheckHudOverlay::render
        );

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            pendingSubmittedPassword = null;
            sessionKey = null;
            ClientProfileCache.clear();
            CheckHudOverlay.reset();
        });
    }

    private static void sendSuspiciousChunks(Minecraft client, SecretKey aesKey, List<String> findings) {
        if (findings == null || findings.isEmpty() || aesKey == null) {
            return;
        }
        List<byte[]> suspiciousChunks = new java.util.ArrayList<>();
        String batchId = java.util.UUID.randomUUID().toString().substring(0, 8);
        int chunkSize = 80;
        int totalChunks = (findings.size() + chunkSize - 1) / chunkSize;
        for (int i = 0; i < totalChunks; i++) {
            int from = i * chunkSize;
            int to = Math.min(findings.size(), from + chunkSize);
            List<String> slice = findings.subList(from, to);
            try {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(baos);
                out.writeInt(slice.size());
                for (String f : slice) {
                    out.writeUTF(f.length() > 250 ? f.substring(0, 250) : f);
                }
                out.flush();
                suspiciousChunks.add(PacketCrypto.encrypt(aesKey, baos.toByteArray()));
            } catch (Exception ignored) {
            }
        }

        client.execute(() -> {
            if (!suspiciousChunks.isEmpty() && ClientPlayNetworking.canSend(SuspiciousChunkPayload.TYPE)) {
                for (int i = 0; i < suspiciousChunks.size(); i++) {
                    ClientPlayNetworking.send(new SuspiciousChunkPayload(
                            batchId, i, suspiciousChunks.size(), suspiciousChunks.get(i)
                    ));
                }
            }
        });
    }

    private static String extractAuthPassword(String commandWithoutSlash) {
        String[] parts = commandWithoutSlash.split("\\s+", 2);
        if (parts.length < 2) {
            return null;
        }
        String cmd = parts[0].toLowerCase();
        if (cmd.equals("r") || cmd.equals("register") || cmd.equals("l") || cmd.equals("login")) {
            String pass = parts[1].trim();
            return pass.isEmpty() ? null : pass;
        }
        return null;
    }
}
