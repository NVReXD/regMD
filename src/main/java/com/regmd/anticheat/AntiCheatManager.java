package com.regmd.anticheat;

import com.regmd.RegMdMod;
import com.regmd.admin.AdminManager;
import com.regmd.auth.AuthManager;
import com.regmd.crypto.PacketCrypto;
import com.regmd.network.AdminModInspectPayload;
import com.regmd.network.ModListChunkPayload;
import com.regmd.network.ModListRequestPayload;
import com.regmd.network.SuspiciousChunkPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import javax.crypto.SecretKey;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side anti-cheat manager coordinating mod hash dumps and suspicious class alerts.
 */
public class AntiCheatManager {
    private static final AntiCheatManager INSTANCE = new AntiCheatManager();
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm:ss").withZone(ZoneId.systemDefault());

    private final AntiCheatStorage storage = new AntiCheatStorage();
    private final Map<String, PendingModDump> pendingDumps = new ConcurrentHashMap<>();
    private final Map<String, PendingSuspiciousBatch> pendingSuspicious = new ConcurrentHashMap<>();

    private AntiCheatManager() {
    }

    public static AntiCheatManager getInstance() {
        return INSTANCE;
    }

    public AntiCheatStorage getStorage() {
        return storage;
    }

    public void requestModList(CommandSourceStack source, ServerPlayer target) {
        String requestId = UUID.randomUUID().toString().substring(0, 8);
        ServerPlayer requesterPlayer = source.getPlayer();
        UUID requesterUuid = requesterPlayer != null ? requesterPlayer.getUUID() : null;

        pendingDumps.put(requestId, new PendingModDump(
                requesterUuid,
                target.getGameProfile().name(),
                target.getUUID()
        ));
        ServerPlayNetworking.send(target, new ModListRequestPayload(requestId));
    }

    public void onModListChunk(MinecraftServer server, ServerPlayer player, ModListChunkPayload payload) {
        PendingModDump pending = pendingDumps.get(payload.requestId());
        if (pending == null || !pending.targetUuid.equals(player.getUUID())) {
            return;
        }
        SecretKey aesKey = AuthManager.getInstance().getSessionKey(player.getUUID());
        if (aesKey == null) {
            return;
        }
        List<ModListChunkPayload.ModEntry> decodedEntries = new ArrayList<>();
        try {
            byte[] plain = PacketCrypto.decrypt(aesKey, payload.encryptedEntries());
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain))) {
                int count = Math.min(in.readInt(), 128);
                for (int i = 0; i < count; i++) {
                    decodedEntries.add(new ModListChunkPayload.ModEntry(
                            in.readUTF(),
                            in.readUTF(),
                            in.readUTF(),
                            in.readUTF(),
                            in.readUTF()
                    ));
                }
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.warn("[RegMD-AC] Failed to decrypt mod list chunk from {}: {}", player.getGameProfile().name(), e.getMessage());
            return;
        }

        pending.chunks.put(payload.chunkIndex(), decodedEntries);
        if (pending.chunks.size() < payload.totalChunks()) {
            return;
        }
        pendingDumps.remove(payload.requestId());

        List<ModListChunkPayload.ModEntry> allMods = new ArrayList<>();
        for (int i = 0; i < payload.totalChunks(); i++) {
            List<ModListChunkPayload.ModEntry> chunk = pending.chunks.get(i);
            if (chunk != null) {
                allMods.addAll(chunk);
            }
        }

        try {
            Path savedPath = storage.saveModDump(pending.targetName, pending.targetUuid, allMods);
            long modsCount = allMods.stream().filter(m -> !"resourcepack".equals(m.modId()) && !"shaderpack".equals(m.modId())).count();
            long rpCount = allMods.stream().filter(m -> "resourcepack".equals(m.modId())).count();
            long spCount = allMods.stream().filter(m -> "shaderpack".equals(m.modId())).count();
            String msg = "[RegMD-AC] Сохранено (" + modsCount + " модов, " + rpCount + " ресурспаков, " + spCount + " шейдеров) игрока "
                    + pending.targetName + " в: " + savedPath.toAbsolutePath();
            RegMdMod.LOGGER.info(msg);
            if (pending.requesterUuid != null) {
                ServerPlayer requester = server.getPlayerList().getPlayer(pending.requesterUuid);
                if (requester != null) {
                    requester.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.GREEN));
                    if (AdminManager.isOwnerOp(requester)) {
                        List<String> findings = storage.getFindingsForPlayer(pending.targetName);
                        ServerPlayNetworking.send(requester, new AdminModInspectPayload(pending.targetName, allMods, findings));
                    }
                }
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.error("Failed to save mod dump for {}", pending.targetName, e);
            if (pending.requesterUuid != null) {
                ServerPlayer requester = server.getPlayerList().getPlayer(pending.requesterUuid);
                if (requester != null) {
                    requester.sendSystemMessage(Component.literal("[RegMD-AC] Ошибка сохранения списка модов: " + e.getMessage())
                            .withStyle(ChatFormatting.RED));
                }
            }
        }
    }

    public void onSuspiciousChunk(MinecraftServer server, ServerPlayer player, SuspiciousChunkPayload payload) {
        SecretKey aesKey = AuthManager.getInstance().getSessionKey(player.getUUID());
        if (aesKey == null) {
            return;
        }
        List<String> decoded = new ArrayList<>();
        try {
            byte[] plain = PacketCrypto.decrypt(aesKey, payload.encryptedFindings());
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain))) {
                int count = Math.min(in.readInt(), 500);
                for (int i = 0; i < count; i++) {
                    decoded.add(in.readUTF());
                }
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.warn("[RegMD-AC] Failed to decrypt suspicious chunk from {}: {}", player.getGameProfile().name(), e.getMessage());
            return;
        }

        String key = player.getUUID() + "|" + payload.batchId();
        PendingSuspiciousBatch batch = pendingSuspicious.computeIfAbsent(key, k -> new PendingSuspiciousBatch(player.getUUID()));
        batch.chunks.put(payload.chunkIndex(), decoded);
        if (batch.chunks.size() < payload.totalChunks()) {
            return;
        }
        pendingSuspicious.remove(key);

        List<String> allFindings = new ArrayList<>();
        for (int i = 0; i < payload.totalChunks(); i++) {
            List<String> chunk = batch.chunks.get(i);
            if (chunk != null) {
                allFindings.addAll(chunk);
            }
        }
        onSuspiciousClasses(server, player, allFindings);
    }

    public void onSuspiciousClasses(MinecraftServer server, ServerPlayer player, List<String> findings) {
        if (findings == null || findings.isEmpty()) {
            return;
        }
        String playerName = player.getGameProfile().name();
        UUID uuid = player.getUUID();

        RegMdMod.LOGGER.warn(
                "[RegMD-AC] Подозрительные классы у игрока {} ({}): {}",
                playerName, uuid, String.join(", ", findings)
        );

        Component alertMsg = formatAlertMessage(playerName, findings, System.currentTimeMillis(), false);
        Set<String> notifiedOnlineOps = new HashSet<>();
        for (ServerPlayer online : server.getPlayerList().getPlayers()) {
            if (!online.getUUID().equals(uuid) && isOpPlayer(online)) {
                online.sendSystemMessage(alertMsg);
                notifiedOnlineOps.add(online.getUUID().toString());
            }
        }

        storage.recordSuspiciousAlert(playerName, uuid, findings, notifiedOnlineOps);
    }

    public void deliverUnreadAlerts(ServerPlayer opPlayer) {
        List<AntiCheatStorage.SuspiciousAlert> unread = storage.consumeUnreadForOp(opPlayer.getUUID());
        if (unread.isEmpty()) {
            return;
        }
        opPlayer.sendSystemMessage(Component.literal("[RegMD-AC] Подозрительные классы у игроков (оффлайн-отчёт):")
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        for (AntiCheatStorage.SuspiciousAlert alert : unread) {
            opPlayer.sendSystemMessage(formatAlertMessage(alert.playerName, alert.findings, alert.timestamp, true));
        }
    }

    private static Component formatAlertMessage(String playerName, List<String> findings, long timestamp, boolean includeTime) {
        String preview = findings.size() <= 3
                ? String.join(", ", findings)
                : String.join(", ", findings.subList(0, 3)) + " (и ещё " + (findings.size() - 3) + ")";
        String prefix = includeTime ? "[" + TIME_FMT.format(Instant.ofEpochMilli(timestamp)) + "] " : "";
        return Component.literal(prefix + "[RegMD-AC ⚠] ")
                .withStyle(ChatFormatting.RED)
                .append(Component.literal("Игрок ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(playerName).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(" → Подозрительные классы: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(preview).withStyle(ChatFormatting.GOLD));
    }

    private static boolean isOpPlayer(ServerPlayer player) {
        return Commands.LEVEL_GAMEMASTERS.check(player.permissions());
    }

    private static final class PendingModDump {
        final UUID requesterUuid;
        final String targetName;
        final UUID targetUuid;
        final Map<Integer, List<ModListChunkPayload.ModEntry>> chunks = new ConcurrentHashMap<>();

        PendingModDump(UUID requesterUuid, String targetName, UUID targetUuid) {
            this.requesterUuid = requesterUuid;
            this.targetName = targetName;
            this.targetUuid = targetUuid;
        }
    }

    private static final class PendingSuspiciousBatch {
        final UUID playerUuid;
        final Map<Integer, List<String>> chunks = new ConcurrentHashMap<>();

        PendingSuspiciousBatch(UUID playerUuid) {
            this.playerUuid = playerUuid;
        }
    }
}
