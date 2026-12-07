package com.regmd.admin;

import com.regmd.anticheat.AntiCheatManager;
import com.regmd.anticheat.AntiCheatStorage;
import com.regmd.anticheat.CheckManager;
import com.regmd.auth.AuthManager;
import com.regmd.auth.HwidBanStorage;
import com.regmd.network.AdminActionPayload;
import com.regmd.network.AdminDashboardPayload;
import com.regmd.network.ProfileSyncPayload;
import com.regmd.network.ServerStatsSyncPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Manages player prefixes, nick colors, server-side /vanish, and rolling server TPS/MSPT stats.
 */
public class AdminManager {
    private static final AdminManager INSTANCE = new AdminManager();
    private static final int STATS_SYNC_INTERVAL_TICKS = 20;

    private final PlayerProfileStorage storage = new PlayerProfileStorage();
    private long lastStatsSyncTimeNanos = System.nanoTime();
    private int tickCounter = 0;
    private volatile double lastTps = 20.0;
    private volatile double lastMspt = 0.0;

    private AdminManager() {
    }

    public static AdminManager getInstance() {
        return INSTANCE;
    }

    public PlayerProfileStorage getStorage() {
        return storage;
    }

    public boolean isVanished(UUID uuid) {
        return storage.getOrDefault(uuid).vanished();
    }

    public boolean isHiddenInTab(UUID uuid) {
        PlayerProfileStorage.PlayerProfile p = storage.getOrDefault(uuid);
        return p.vanished() && p.hideInTab();
    }

    public static boolean canSeeVanished(ServerPlayer viewer) {
        return Commands.LEVEL_GAMEMASTERS.check(viewer.permissions());
    }

    public void onPlayerJoin(MinecraftServer server, ServerPlayer joining) {
        if (isVanished(joining.getUUID())) {
            joining.setInvisible(true);
            joining.setSilent(true);
            if (isHiddenInTab(joining.getUUID())) {
                for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                    if (!other.getUUID().equals(joining.getUUID())) {
                        other.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(joining.getUUID())));
                    }
                }
            }
        }

        List<UUID> hidden = new ArrayList<>();
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (!other.getUUID().equals(joining.getUUID()) && isHiddenInTab(other.getUUID())) {
                hidden.add(other.getUUID());
            }
        }
        if (!hidden.isEmpty()) {
            joining.connection.send(new ClientboundPlayerInfoRemovePacket(hidden));
        }

        syncAllProfiles(server);
    }

    public void tick(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (isVanished(player.getUUID())) {
                if (!player.isInvisible()) {
                    player.setInvisible(true);
                }
                if (!player.isSilent()) {
                    player.setSilent(true);
                }
            }
        }

        tickCounter++;
        if (tickCounter >= STATS_SYNC_INTERVAL_TICKS) {
            long now = System.nanoTime();
            long elapsedNanos = Math.max(1L, now - lastStatsSyncTimeNanos);
            lastStatsSyncTimeNanos = now;

            double tps = Math.min(20.0, (tickCounter * 1_000_000_000.0) / elapsedNanos);
            double mspt = server.getAverageTickTimeNanos() / 1_000_000.0;
            lastTps = tps;
            lastMspt = mspt;
            tickCounter = 0;

            ServerStatsSyncPayload statsPayload = new ServerStatsSyncPayload(tps, mspt);
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                ServerPlayNetworking.send(player, statsPayload);
            }
        }
    }

    public void setPrefix(MinecraftServer server, UUID targetUuid, String prefix) {
        storage.setPrefix(targetUuid, prefix);
        syncAllProfiles(server);
    }

    public void setNickColor(MinecraftServer server, UUID targetUuid, String color) {
        storage.setNickColor(targetUuid, color);
        syncAllProfiles(server);
    }

    public boolean toggleVanish(MinecraftServer server, ServerPlayer admin) {
        boolean next = !isVanished(admin.getUUID());
        setVanished(server, admin, next, true);
        return next;
    }

    public void setVanished(MinecraftServer server, ServerPlayer target, boolean vanished, boolean hideInTab) {
        storage.setVanished(target.getUUID(), vanished, hideInTab);
        target.setInvisible(vanished);
        target.setSilent(vanished);

        if (vanished) {
            for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
                if (viewer.getUUID().equals(target.getUUID())) {
                    continue;
                }
                if (!canSeeVanished(viewer)) {
                    viewer.connection.send(new ClientboundRemoveEntitiesPacket(target.getId()));
                }
                if (hideInTab) {
                    viewer.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(target.getUUID())));
                }
            }
            if (!hideInTab) {
                ClientboundPlayerInfoUpdatePacket addTab = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target));
                for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
                    if (!viewer.getUUID().equals(target.getUUID())) {
                        viewer.connection.send(addTab);
                    }
                }
            }
            target.sendSystemMessage(Component.literal(
                    "[RegMD] Ваниш ВКЛ (" + (hideInTab ? "скрыт в Tab" : "виден в Tab") + ")."
            ).withStyle(ChatFormatting.GREEN));
        } else {
            ClientboundPlayerInfoUpdatePacket addTab = ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(target));
            for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
                if (!viewer.getUUID().equals(target.getUUID())) {
                    viewer.connection.send(addTab);
                }
            }
            ServerLevel level = target.level();
            level.getChunkSource().removeEntity(target);
            level.getChunkSource().addEntity(target);
            target.sendSystemMessage(Component.literal("[RegMD] Ваниш ВЫКЛ — вы снова видимы.").withStyle(ChatFormatting.YELLOW));
        }

        syncAllProfiles(server);
    }

    public boolean handleChatMessage(MinecraftServer server, ServerPlayer sender, String rawMessage) {
        PlayerProfileStorage.PlayerProfile profile = storage.getOrDefault(sender.getUUID());
        boolean hasPrefix = profile.prefix() != null && !profile.prefix().isEmpty();
        boolean hasColor = profile.nickColor() != null && !profile.nickColor().isEmpty();
        if (!hasPrefix && !hasColor) {
            return true;
        }

        Component formatted = TextFormatUtil.formatDisplayName(
                        sender.getGameProfile().name(),
                        profile.prefix(),
                        profile.nickColor(),
                        false
                ).copy()
                .append(Component.literal(": ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(rawMessage).withStyle(ChatFormatting.WHITE));

        for (ServerPlayer recipient : server.getPlayerList().getPlayers()) {
            recipient.sendSystemMessage(formatted);
        }
        server.sendSystemMessage(formatted);
        return false;
    }

    public void syncAllProfiles(MinecraftServer server) {
        List<ProfileSyncPayload.Entry> entries = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerProfileStorage.PlayerProfile prof = storage.getOrDefault(p.getUUID());
            entries.add(new ProfileSyncPayload.Entry(p.getUUID(), prof.prefix(), prof.nickColor(), prof.vanished(), prof.hideInTab()));
        }
        ProfileSyncPayload payload = new ProfileSyncPayload(entries);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(p, payload);
        }
    }

    public static boolean isOwnerOp(ServerPlayer player) {
        return Commands.LEVEL_OWNERS.check(player.permissions());
    }

    public void sendDashboard(MinecraftServer server, ServerPlayer opPlayer) {
        if (!isOwnerOp(opPlayer)) {
            opPlayer.sendSystemMessage(Component.literal("[RegMD] Меню /adm доступно только OP 4 уровня.").withStyle(ChatFormatting.RED));
            return;
        }

        List<AntiCheatStorage.SuspiciousAlert> recentAlerts = AntiCheatManager.getInstance().getStorage().getRecentAlerts();

        List<AdminDashboardPayload.PlayerRow> playerRows = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PlayerProfileStorage.PlayerProfile prof = storage.getOrDefault(p.getUUID());
            String hwid = AuthManager.getInstance().getSessionHwid(p.getUUID());
            String hwidShort = (hwid != null && hwid.length() > 12) ? hwid.substring(0, 12) + "..." : (hwid != null ? hwid : "-");
            String name = p.getGameProfile().name();
            int alertCount = (int) recentAlerts.stream()
                    .filter(a -> a.playerName != null && a.playerName.equalsIgnoreCase(name))
                    .count();
            playerRows.add(new AdminDashboardPayload.PlayerRow(
                    p.getUUID(),
                    name,
                    p.connection.latency(),
                    hwidShort,
                    prof.prefix(),
                    prof.nickColor(),
                    prof.vanished(),
                    prof.hideInTab(),
                    alertCount
            ));
        }

        List<AdminDashboardPayload.AlertRow> alertRows = new ArrayList<>();
        int start = Math.max(0, recentAlerts.size() - 30);
        for (int i = recentAlerts.size() - 1; i >= start; i--) {
            AntiCheatStorage.SuspiciousAlert a = recentAlerts.get(i);
            String preview = a.findings == null || a.findings.isEmpty()
                    ? "-"
                    : (a.findings.size() <= 2 ? String.join(", ", a.findings) : a.findings.get(0) + " (+" + (a.findings.size() - 1) + ")");
            if (preview.length() > 240) {
                preview = preview.substring(0, 240) + "...";
            }
            alertRows.add(new AdminDashboardPayload.AlertRow(
                    a.playerName != null ? a.playerName : "unknown",
                    a.timestamp,
                    preview,
                    a.findings != null ? a.findings.size() : 0
            ));
        }

        List<AdminDashboardPayload.BanRow> banRows = new ArrayList<>();
        for (HwidBanStorage.HwidBanRecord b : AuthManager.getInstance().getHwidBanStorage().listBans()) {
            String shortHwid = b.hwid().length() > 12 ? b.hwid().substring(0, 12) + "..." : b.hwid();
            String names = (b.caughtUsernames() != null && !b.caughtUsernames().isEmpty())
                    ? String.join(", ", b.caughtUsernames())
                    : b.primaryUsername();
            banRows.add(new AdminDashboardPayload.BanRow(shortHwid, b.hwid(), names, b.reason()));
        }

        ServerPlayNetworking.send(opPlayer, new AdminDashboardPayload(lastTps, lastMspt, playerRows, alertRows, banRows));
    }

    public void handleAdminAction(MinecraftServer server, ServerPlayer actor, AdminActionPayload payload) {
        if (!isOwnerOp(actor)) {
            actor.sendSystemMessage(Component.literal("[RegMD] Недостаточно прав (требуется OP 4 уровня).").withStyle(ChatFormatting.RED));
            return;
        }

        switch (payload.action()) {
            case "REFRESH" -> sendDashboard(server, actor);
            case "MOD_DUMP" -> {
                ServerPlayer target = server.getPlayerList().getPlayerByName(payload.target());
                if (target != null) {
                    AntiCheatManager.getInstance().requestModList(actor.createCommandSourceStack(), target);
                    actor.sendSystemMessage(Component.literal("[RegMD-AC] Запрос списка модов отправлен игроку " + target.getGameProfile().name() + "...")
                            .withStyle(ChatFormatting.AQUA));
                }
            }
            case "CLEAR_ALERTS" -> {
                AntiCheatStorage.ClearResult res = AntiCheatManager.getInstance().getStorage().clearPlayerData(payload.target());
                actor.sendSystemMessage(Component.literal(
                        "[RegMD-AC] Очищено для " + payload.target() + ": файлов = " + res.deletedFiles() + ", алертов = " + res.removedAlerts()
                ).withStyle(ChatFormatting.GREEN));
                sendDashboard(server, actor);
            }
            case "BAN_HWID" -> {
                String resolved = AuthManager.getInstance().banHwidByTarget(
                        server, payload.target(), payload.arg1(), actor.getGameProfile().name()
                );
                if (resolved != null) {
                    actor.sendSystemMessage(Component.literal("[RegMD] Игрок " + resolved + " забанен по HWID.")
                            .withStyle(ChatFormatting.GREEN));
                } else {
                    actor.sendSystemMessage(Component.literal("[RegMD] HWID для '" + payload.target() + "' не найден.")
                            .withStyle(ChatFormatting.RED));
                }
                sendDashboard(server, actor);
            }
            case "UNBAN_HWID" -> {
                HwidBanStorage.HwidBanRecord removed = AuthManager.getInstance().getHwidBanStorage().unban(payload.target());
                if (removed != null) {
                    actor.sendSystemMessage(Component.literal("[RegMD] HWID-бан снят.")
                            .withStyle(ChatFormatting.GREEN));
                }
                sendDashboard(server, actor);
            }
            case "SET_VANISH" -> {
                ServerPlayer target = payload.target().isBlank()
                        ? actor
                        : server.getPlayerList().getPlayerByName(payload.target());
                if (target != null) {
                    boolean vanished = "1".equals(payload.arg1()) || "true".equalsIgnoreCase(payload.arg1());
                    boolean hideInTab = "1".equals(payload.arg2()) || "true".equalsIgnoreCase(payload.arg2());
                    setVanished(server, target, vanished, hideInTab);
                }
                sendDashboard(server, actor);
            }
            case "SET_PROFILE" -> {
                ServerPlayer target = server.getPlayerList().getPlayerByName(payload.target());
                if (target != null) {
                    storage.setPrefix(target.getUUID(), payload.arg1());
                    storage.setNickColor(target.getUUID(), payload.arg2());
                    syncAllProfiles(server);
                    actor.sendSystemMessage(Component.literal("[RegMD] Профиль игрока " + target.getGameProfile().name() + " обновлён.")
                            .withStyle(ChatFormatting.GREEN));
                }
                sendDashboard(server, actor);
            }
            case "START_CHECK" -> {
                ServerPlayer target = server.getPlayerList().getPlayerByName(payload.target());
                if (target != null) {
                    CheckManager.getInstance().startCheck(server, actor.createCommandSourceStack(), target, payload.arg1());
                }
                sendDashboard(server, actor);
            }
            case "STOP_CHECK" -> {
                ServerPlayer target = server.getPlayerList().getPlayerByName(payload.target());
                if (target != null) {
                    CheckManager.getInstance().stopCheck(server, actor.createCommandSourceStack(), target);
                }
                sendDashboard(server, actor);
            }
            default -> {
            }
        }
    }
}
