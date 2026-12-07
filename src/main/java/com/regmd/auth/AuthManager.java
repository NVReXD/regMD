package com.regmd.auth;

import com.regmd.RegMdMod;
import com.regmd.admin.AdminManager;
import com.regmd.anticheat.AntiCheatManager;
import com.regmd.crypto.PacketCrypto;
import com.regmd.network.AuthPromptPayload;
import com.regmd.network.AuthSuccessPayload;
import com.regmd.network.AutoLoginPayload;
import com.regmd.network.EncryptedHelloPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.crypto.SecretKey;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.MessageDigest;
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
import java.util.stream.Collectors;

/**
 * Manages player authentication state, Spectator (mode 3) lock, movement freeze,
 * and teleportation below bedrock while registering or logging in.
 */
public class AuthManager {
    private static final AuthManager INSTANCE = new AuthManager();
    private static final int MIN_PASSWORD_LENGTH = 4;
    private static final double BELOW_BEDROCK_OFFSET = 3.0;
    private static final int REMINDER_INTERVAL_TICKS = 80;
    private static final int CHALLENGE_TIMEOUT_TICKS = 100;
    private static final DateTimeFormatter ALERT_TIME_FMT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm:ss").withZone(ZoneId.systemDefault());

    private final AuthStorage storage = new AuthStorage();
    private final SmurfAlertStorage smurfAlerts = new SmurfAlertStorage();
    private final HwidBanStorage hwidBans = new HwidBanStorage();
    private final Set<UUID> authenticatedPlayers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, PendingAuthState> pendingPlayers = new ConcurrentHashMap<>();
    private final Map<UUID, String> sessionHwids = new ConcurrentHashMap<>();
    private final Map<UUID, SecretKey> sessionKeys = new ConcurrentHashMap<>();

    private AuthManager() {
    }

    public static AuthManager getInstance() {
        return INSTANCE;
    }

    public boolean isAuthenticated(UUID uuid) {
        return authenticatedPlayers.contains(uuid);
    }

    public boolean isRegistered(UUID uuid) {
        return storage.isRegistered(uuid);
    }

    public SecretKey getSessionKey(UUID uuid) {
        return sessionKeys.get(uuid);
    }

    public String getSessionHwid(UUID uuid) {
        String hwid = sessionHwids.get(uuid);
        if (hwid != null) {
            return hwid;
        }
        AuthStorage.AccountRecord rec = storage.getAccount(uuid);
        return rec != null ? rec.hwid() : null;
    }

    public void onPlayerJoin(ServerPlayer player) {
        UUID uuid = player.getUUID();
        authenticatedPlayers.remove(uuid);

        GameType originalMode = player.gameMode.getGameModeForPlayer();
        if (originalMode == null) {
            originalMode = GameType.SURVIVAL;
        }

        ServerLevel level = player.level();
        double origX = player.getX();
        double origY = player.getY();
        double origZ = player.getZ();
        float origYRot = player.getYRot();
        float origXRot = player.getXRot();

        double holdX = origX;
        double holdY = level.getMinY() - BELOW_BEDROCK_OFFSET;
        double holdZ = origZ;

        KeyPair serverKeyPair = PacketCrypto.generateKeyPair();
        byte[] challenge = PacketCrypto.randomChallenge();

        PendingAuthState state = new PendingAuthState(
                originalMode,
                level.dimension(),
                origX, origY, origZ,
                origYRot, origXRot,
                holdX, holdY, holdZ,
                serverKeyPair,
                challenge
        );
        pendingPlayers.put(uuid, state);

        player.setGameMode(GameType.SPECTATOR);
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        player.teleportTo(level, holdX, holdY, holdZ, Set.of(), origYRot, origXRot, true);

        boolean registered = storage.isRegistered(uuid);
        sendPrompt(player, registered, serverKeyPair.getPublic().getEncoded(), challenge);
    }

    public void onPlayerDisconnect(ServerPlayer player) {
        UUID uuid = player.getUUID();
        sessionHwids.remove(uuid);
        sessionKeys.remove(uuid);
        PendingAuthState state = pendingPlayers.remove(uuid);
        if (!authenticatedPlayers.remove(uuid) && state != null) {
            // Restore original position and game mode before player data is saved on disconnect.
            restoreState(player, state);
        }
    }

    public void tick(MinecraftServer server) {
        for (Map.Entry<UUID, PendingAuthState> entry : pendingPlayers.entrySet()) {
            UUID uuid = entry.getKey();
            if (authenticatedPlayers.contains(uuid)) {
                continue;
            }
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player == null) {
                continue;
            }

            PendingAuthState state = entry.getValue();
            if (!state.challengeVerified) {
                state.ticksSinceJoin++;
                if (state.ticksSinceJoin >= CHALLENGE_TIMEOUT_TICKS) {
                    RegMdMod.LOGGER.warn("[RegMD-AC] Игрок {} кикнут: не прошёл challenge-проверку клиента RegMD.", player.getGameProfile().name());
                    player.connection.disconnect(Component.literal(
                            "Требуется клиент с модом RegMD (таймаут проверки безопасности)."
                    ).withStyle(ChatFormatting.RED));
                    continue;
                }
            }
            if (player.gameMode.getGameModeForPlayer() != GameType.SPECTATOR) {
                player.setGameMode(GameType.SPECTATOR);
            }

            double distSq = player.position().distanceToSqr(state.holdX, state.holdY, state.holdZ);
            if (distSq > 0.0001 || player.getDeltaMovement().lengthSqr() > 0.0001) {
                player.setDeltaMovement(Vec3.ZERO);
                player.fallDistance = 0;
                player.connection.teleport(state.holdX, state.holdY, state.holdZ, state.origYRot, state.origXRot);
            }

            state.ticksSinceReminder++;
            if (state.ticksSinceReminder >= REMINDER_INTERVAL_TICKS) {
                state.ticksSinceReminder = 0;
                sendActionBarReminder(player, storage.isRegistered(uuid));
            }
        }
    }

    public void onEncryptedHello(MinecraftServer server, ServerPlayer player, EncryptedHelloPayload payload) {
        UUID uuid = player.getUUID();
        PendingAuthState state = pendingPlayers.get(uuid);
        if (state == null || state.challengeVerified) {
            return;
        }
        try {
            SecretKey aesKey = PacketCrypto.deriveSessionKey(
                    state.serverKeyPair.getPrivate(),
                    payload.clientPublicKey(),
                    state.challenge
            );
            byte[] plain = PacketCrypto.decrypt(aesKey, payload.encryptedData());

            String hwid;
            List<String> findings;
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(plain))) {
                int chLen = in.readInt();
                if (chLen != state.challenge.length) {
                    throw new IllegalArgumentException("Challenge length mismatch");
                }
                byte[] echoed = in.readNBytes(chLen);
                if (!MessageDigest.isEqual(echoed, state.challenge)) {
                    throw new IllegalArgumentException("Challenge mismatch");
                }
                hwid = in.readUTF();
                int count = Math.min(in.readInt(), 2000);
                findings = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    findings.add(in.readUTF());
                }
            }

            state.challengeVerified = true;
            sessionKeys.put(uuid, aesKey);
            AntiCheatManager.getInstance().onSuspiciousClasses(server, player, findings);
            onHwidHello(player, hwid);
        } catch (Exception e) {
            RegMdMod.LOGGER.warn("[RegMD-AC] Ошибка расшифровки/проверки handshake от {}: {}", player.getGameProfile().name(), e.getMessage());
            player.connection.disconnect(Component.literal(
                    "Ошибка проверки безопасности клиента RegMD."
            ).withStyle(ChatFormatting.RED));
        }
    }

    public void onEncryptedAutoLogin(ServerPlayer player, AutoLoginPayload payload) {
        SecretKey aesKey = sessionKeys.get(player.getUUID());
        if (aesKey == null) {
            return;
        }
        try {
            byte[] plain = PacketCrypto.decrypt(aesKey, payload.encryptedPassword());
            String password = new String(plain, StandardCharsets.UTF_8);
            login(player, password, true);
        } catch (Exception e) {
            RegMdMod.LOGGER.warn("[RegMD] Failed to decrypt auto-login from {}: {}", player.getGameProfile().name(), e.getMessage());
        }
    }

    public void onHwidHello(ServerPlayer player, String hwid) {
        if (hwid == null || hwid.isBlank()) {
            return;
        }
        UUID uuid = player.getUUID();
        sessionHwids.put(uuid, hwid);

        HwidBanStorage.HwidBanRecord ban = hwidBans.getBan(hwid);
        if (ban != null) {
            hwidBans.recordCaughtUsername(hwid, player.getGameProfile().name());
            RegMdMod.LOGGER.warn(
                    "[RegMD-Ban] Отклонён вход забаненного по HWID игрока {} (UUID: {}, HWID: {}, причина: {})",
                    player.getGameProfile().name(), uuid, hwid, ban.reason()
            );
            player.connection.disconnect(Component.literal(
                    "Вы забанены по железу (HWID).\nПричина: " + ban.reason()
            ).withStyle(ChatFormatting.RED));
            return;
        }

        if (isAuthenticated(uuid)) {
            return;
        }
        PendingAuthState state = pendingPlayers.get(uuid);
        if (state != null) {
            state.pendingHwid = hwid;
        }

        List<AuthStorage.AccountRecord> otherAccounts = storage.findAccountsByHwid(hwid, uuid);
        if (!otherAccounts.isEmpty()) {
            handleSmurfAttempt(player, hwid, otherAccounts);
        }

        AuthStorage.AccountRecord record = storage.getAccount(uuid);
        if (record != null && record.hwid() != null && !record.hwid().isEmpty()
                && PasswordHasher.constantTimeEquals(hwid, record.hwid())) {
            completeAuth(player, false, "[RegMD] Вход выполнен автоматически по HWID!");
        }
    }

    public boolean register(ServerPlayer player, String password) {
        UUID uuid = player.getUUID();
        if (isAuthenticated(uuid)) {
            player.sendSystemMessage(Component.literal("[RegMD] Вы уже авторизованы.").withStyle(ChatFormatting.YELLOW));
            return false;
        }
        PendingAuthState state = pendingPlayers.get(uuid);
        if (state == null || !state.challengeVerified) {
            player.sendSystemMessage(Component.literal("[RegMD] Ожидание проверки клиента с модом RegMD...").withStyle(ChatFormatting.RED));
            return false;
        }
        if (storage.isRegistered(uuid)) {
            player.sendSystemMessage(Component.literal("[RegMD] Вы уже зарегистрированы! Используйте /l <пароль>").withStyle(ChatFormatting.RED));
            return false;
        }
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.contains(" ")) {
            player.sendSystemMessage(Component.literal("[RegMD] Пароль должен быть не короче " + MIN_PASSWORD_LENGTH + " символов и без пробелов.").withStyle(ChatFormatting.RED));
            return false;
        }

        String hash = PasswordHasher.sha256(password);
        String hwid = state.pendingHwid;
        storage.register(uuid, player.getGameProfile().name(), hash, hwid);
        completeAuth(player, true, "[RegMD] Регистрация завершена! Пароль (SHA-256) и HWID сохранены.");
        return true;
    }

    public boolean login(ServerPlayer player, String password, boolean isAutoLogin) {
        UUID uuid = player.getUUID();
        if (isAuthenticated(uuid)) {
            if (!isAutoLogin) {
                player.sendSystemMessage(Component.literal("[RegMD] Вы уже авторизованы.").withStyle(ChatFormatting.YELLOW));
            }
            return false;
        }
        PendingAuthState state = pendingPlayers.get(uuid);
        if (state == null || !state.challengeVerified) {
            if (!isAutoLogin) {
                player.sendSystemMessage(Component.literal("[RegMD] Ожидание проверки клиента с модом RegMD...").withStyle(ChatFormatting.RED));
            }
            return false;
        }

        AuthStorage.AccountRecord record = storage.getAccount(uuid);
        if (record == null) {
            player.sendSystemMessage(Component.literal("[RegMD] Аккаунт не найден! Введите /r <пароль>").withStyle(ChatFormatting.RED));
            return false;
        }

        if (!PasswordHasher.matches(password, record.sha256())) {
            String msg = isAutoLogin
                    ? "[RegMD] Авто-вход не удался (неверный сохранённый пароль). Введите /l <пароль>"
                    : "[RegMD] Неверный пароль! Попробуйте ещё раз.";
            player.sendSystemMessage(Component.literal(msg).withStyle(ChatFormatting.RED));
            return false;
        }

        if ((record.hwid() == null || record.hwid().isEmpty()) && state.pendingHwid != null) {
            storage.updateHwid(uuid, state.pendingHwid);
        }

        String msg = isAutoLogin
                ? "[RegMD] Авто-вход выполнен успешно!"
                : "[RegMD] Вы успешно вошли!";
        completeAuth(player, false, msg);
        return true;
    }

    private void completeAuth(ServerPlayer player, boolean registeredNow, String message) {
        UUID uuid = player.getUUID();
        authenticatedPlayers.add(uuid);

        PendingAuthState state = pendingPlayers.remove(uuid);
        if (state != null) {
            restoreState(player, state);
        }

        player.sendSystemMessage(Component.literal(message).withStyle(ChatFormatting.GREEN));
        player.displayClientMessage(Component.literal(message).withStyle(ChatFormatting.GREEN), true);
        ServerPlayNetworking.send(player, new AuthSuccessPayload(registeredNow));

        MinecraftServer srv = player.level().getServer();
        if (srv != null) {
            AdminManager.getInstance().syncAllProfiles(srv);
        }

        if (isOpPlayer(player)) {
            deliverUnreadSmurfAlerts(player);
            AntiCheatManager.getInstance().deliverUnreadAlerts(player);
        }
    }

    private void handleSmurfAttempt(ServerPlayer player, String hwid, List<AuthStorage.AccountRecord> otherAccounts) {
        String altUsername = player.getGameProfile().name();
        String altUuid = player.getUUID().toString();
        String mainUsernames = otherAccounts.stream()
                .map(AuthStorage.AccountRecord::username)
                .distinct()
                .collect(Collectors.joining(", "));
        String mainUuid = otherAccounts.get(0).uuid();

        RegMdMod.LOGGER.warn(
                "[RegMD-Smurf] Обнаружен вход с совпадающим HWID! Основа: {} | Попытка входа на аккаунт: {} (UUID: {}, HWID: {})",
                mainUsernames, altUsername, altUuid, hwid
        );

        Component alertMsg = formatSmurfMessage(mainUsernames, altUsername, System.currentTimeMillis(), false);
        Set<String> notifiedOnlineOps = new HashSet<>();
        MinecraftServer server = player.level().getServer();
        if (server != null) {
            for (ServerPlayer online : server.getPlayerList().getPlayers()) {
                if (!online.getUUID().equals(player.getUUID()) && isOpPlayer(online)) {
                    online.sendSystemMessage(alertMsg);
                    notifiedOnlineOps.add(online.getUUID().toString());
                }
            }
        }

        smurfAlerts.recordAlert(mainUsernames, mainUuid, altUsername, altUuid, hwid, notifiedOnlineOps);
    }

    private void deliverUnreadSmurfAlerts(ServerPlayer opPlayer) {
        List<SmurfAlertStorage.SmurfAlert> unread = smurfAlerts.consumeUnreadForOp(opPlayer.getUUID());
        if (unread.isEmpty()) {
            return;
        }
        opPlayer.sendSystemMessage(Component.literal("[RegMD] Обнаружены попытки входа с чужих аккаунтов (HWID):").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        for (SmurfAlertStorage.SmurfAlert alert : unread) {
            opPlayer.sendSystemMessage(formatSmurfMessage(alert.mainUsername, alert.altUsername, alert.timestamp, true));
        }
    }

    private static Component formatSmurfMessage(String mainUsername, String altUsername, long timestamp, boolean includeTime) {
        String prefix = includeTime ? "[" + ALERT_TIME_FMT.format(Instant.ofEpochMilli(timestamp)) + "] " : "";
        return Component.literal(prefix + "[RegMD ⚠ Смурф] ")
                .withStyle(ChatFormatting.RED)
                .append(Component.literal("Основа: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(mainUsername).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(" → Попытка входа на: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(altUsername).withStyle(ChatFormatting.GOLD));
    }

    public HwidBanStorage getHwidBanStorage() {
        return hwidBans;
    }

    public String banHwidByTarget(MinecraftServer server, String targetName, String reason, String bannedBy) {
        String finalReason = (reason == null || reason.isBlank()) ? "Нарушение правил (читы)" : reason.trim();
        ServerPlayer onlineTarget = server.getPlayerList().getPlayerByName(targetName);
        String hwid = null;
        String resolvedName = targetName;
        String resolvedUuid = "";

        if (onlineTarget != null) {
            resolvedName = onlineTarget.getGameProfile().name();
            resolvedUuid = onlineTarget.getUUID().toString();
            hwid = sessionHwids.get(onlineTarget.getUUID());
            if (hwid == null) {
                AuthStorage.AccountRecord rec = storage.getAccount(onlineTarget.getUUID());
                if (rec != null) {
                    hwid = rec.hwid();
                }
            }
        } else {
            AuthStorage.AccountRecord rec = storage.findByUsername(targetName);
            if (rec != null) {
                resolvedName = rec.username();
                resolvedUuid = rec.uuid();
                hwid = rec.hwid();
            }
        }

        if (hwid == null || hwid.isBlank()) {
            return null;
        }

        List<String> knownUsernames = new ArrayList<>();
        knownUsernames.add(resolvedName);
        for (AuthStorage.AccountRecord acc : storage.findAccountsByHwid(hwid, null)) {
            if (knownUsernames.stream().noneMatch(u -> u.equalsIgnoreCase(acc.username()))) {
                knownUsernames.add(acc.username());
            }
        }

        hwidBans.ban(hwid, resolvedName, knownUsernames, resolvedUuid, finalReason, bannedBy);
        RegMdMod.LOGGER.warn("[RegMD-Ban] {} забанил по HWID игрока {} (HWID: {}, причина: {})", bannedBy, resolvedName, hwid, finalReason);

        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            String pHwid = sessionHwids.get(p.getUUID());
            if (pHwid == null) {
                AuthStorage.AccountRecord rec = storage.getAccount(p.getUUID());
                if (rec != null) {
                    pHwid = rec.hwid();
                }
            }
            if (pHwid != null && PasswordHasher.constantTimeEquals(hwid, pHwid)) {
                p.connection.disconnect(Component.literal(
                        "Вы забанены по железу (HWID).\nПричина: " + finalReason
                ).withStyle(ChatFormatting.RED));
            }
        }
        return resolvedName;
    }

    private static boolean isOpPlayer(ServerPlayer player) {
        return Commands.LEVEL_GAMEMASTERS.check(player.permissions());
    }

    private void restoreState(ServerPlayer player, PendingAuthState state) {
        MinecraftServer server = player.level().getServer();
        ServerLevel targetLevel = server != null ? server.getLevel(state.dimension) : null;
        if (targetLevel == null) {
            targetLevel = player.level();
        }
        player.setGameMode(state.originalGameMode);
        player.setDeltaMovement(Vec3.ZERO);
        player.fallDistance = 0;
        player.teleportTo(targetLevel, state.origX, state.origY, state.origZ, Set.of(), state.origYRot, state.origXRot, true);
    }

    private void sendPrompt(ServerPlayer player, boolean registered, byte[] serverPublicKey, byte[] challenge) {
        if (registered) {
            player.sendSystemMessage(Component.literal("[RegMD] Введите /l <пароль> для входа.").withStyle(ChatFormatting.GOLD));
        } else {
            player.sendSystemMessage(Component.literal("[RegMD] Добро пожаловать! Введите /r <пароль> для регистрации.").withStyle(ChatFormatting.AQUA));
        }
        sendActionBarReminder(player, registered);
        ServerPlayNetworking.send(player, new AuthPromptPayload(registered, serverPublicKey, challenge));
    }

    private void sendActionBarReminder(ServerPlayer player, boolean registered) {
        Component text = registered
                ? Component.literal("Введите /l <пароль> для входа").withStyle(ChatFormatting.YELLOW)
                : Component.literal("Введите /r <пароль> для регистрации").withStyle(ChatFormatting.AQUA);
        player.displayClientMessage(text, true);
    }

    private static final class PendingAuthState {
        final GameType originalGameMode;
        final ResourceKey<Level> dimension;
        final double origX;
        final double origY;
        final double origZ;
        final float origYRot;
        final float origXRot;
        final double holdX;
        final double holdY;
        final double holdZ;
        final KeyPair serverKeyPair;
        final byte[] challenge;
        int ticksSinceReminder = 0;
        int ticksSinceJoin = 0;
        boolean challengeVerified = false;
        String pendingHwid = null;

        PendingAuthState(
                GameType originalGameMode,
                ResourceKey<Level> dimension,
                double origX, double origY, double origZ,
                float origYRot, float origXRot,
                double holdX, double holdY, double holdZ,
                KeyPair serverKeyPair,
                byte[] challenge
        ) {
            this.originalGameMode = originalGameMode;
            this.dimension = dimension;
            this.origX = origX;
            this.origY = origY;
            this.origZ = origZ;
            this.origYRot = origYRot;
            this.origXRot = origXRot;
            this.holdX = holdX;
            this.holdY = holdY;
            this.holdZ = holdZ;
            this.serverKeyPair = serverKeyPair;
            this.challenge = challenge;
        }
    }
}
