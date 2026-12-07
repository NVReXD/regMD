package com.regmd.anticheat;

import com.regmd.RegMdMod;
import com.regmd.auth.AuthManager;
import com.regmd.network.CheckNoticePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.net.URI;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages cheat-check summons (/check, /uncheck) with a 3-minute deadline,
 * optional Discord voice channel link, and automatic HWID ban on disconnect or timeout.
 */
public class CheckManager {
    private static final CheckManager INSTANCE = new CheckManager();
    private static final int CHECK_DURATION_SECONDS = 180;
    private static final int CHECK_DURATION_TICKS = CHECK_DURATION_SECONDS * 20;
    private static final int REMINDER_INTERVAL_TICKS = 300; // every 15s in chat

    private final Map<UUID, CheckSession> activeChecks = new ConcurrentHashMap<>();

    private CheckManager() {
    }

    public static CheckManager getInstance() {
        return INSTANCE;
    }

    public boolean isUnderCheck(UUID uuid) {
        return activeChecks.containsKey(uuid);
    }

    public void startCheck(MinecraftServer server, CommandSourceStack source, ServerPlayer target, String rawInput) {
        String modName = source.getTextName();
        ServerPlayer modPlayer = source.getPlayer();
        UUID modUuid = modPlayer != null ? modPlayer.getUUID() : null;
        ParsedInput parsed = parseDiscordAndDetails(rawInput);

        activeChecks.put(target.getUUID(), new CheckSession(modName, modUuid, parsed.details, parsed.discordUrl, CHECK_DURATION_TICKS));

        ServerPlayNetworking.send(target, new CheckNoticePayload(
                true, modName, parsed.details, parsed.discordUrl, CHECK_DURATION_SECONDS, false
        ));
        if (modPlayer != null && !modPlayer.getUUID().equals(target.getUUID())) {
            ServerPlayNetworking.send(modPlayer, new CheckNoticePayload(
                    true, target.getGameProfile().name(), parsed.details, parsed.discordUrl, CHECK_DURATION_SECONDS, true
            ));
        }
        sendWarningChat(target, modName, parsed.details, parsed.discordUrl, CHECK_DURATION_SECONDS);

        RegMdMod.LOGGER.info("[RegMD-Check] Модератор {} вызвал на проверку игрока {} (3 мин, Discord: {}, детали: {})",
                modName, target.getGameProfile().name(),
                parsed.discordUrl.isEmpty() ? "-" : parsed.discordUrl, parsed.details);
        source.sendSuccess(() -> Component.literal(
                "[RegMD-AC] Игрок " + target.getGameProfile().name()
                        + " вызван на проверку (3 мин). Выход с сервера = авто-HWID бан."
        ).withStyle(ChatFormatting.GOLD), true);
    }

    public void stopCheck(MinecraftServer server, CommandSourceStack source, ServerPlayer target) {
        CheckSession removed = activeChecks.remove(target.getUUID());
        if (removed == null) {
            source.sendFailure(Component.literal("[RegMD-AC] Игрок " + target.getGameProfile().name() + " сейчас не на проверке."));
            return;
        }
        ServerPlayNetworking.send(target, new CheckNoticePayload(false, "", "", "", 0, false));
        clearModeratorHud(server, removed.moderatorUuid);
        target.sendSystemMessage(Component.literal("[RegMD] Проверка завершена. Вы свободны!").withStyle(ChatFormatting.GREEN));
        RegMdMod.LOGGER.info("[RegMD-Check] Проверка игрока {} завершена модератором {}.",
                target.getGameProfile().name(), source.getTextName());
        source.sendSuccess(() -> Component.literal(
                "[RegMD-AC] Проверка игрока " + target.getGameProfile().name() + " завершена."
        ).withStyle(ChatFormatting.GREEN), true);
    }

    public void onPlayerDisconnect(MinecraftServer server, ServerPlayer player) {
        CheckSession session = activeChecks.remove(player.getUUID());
        if (session == null) {
            return;
        }
        clearModeratorHud(server, session.moderatorUuid);
        String reason = "Выход с сервера во время проверки на читы (вызвал: " + session.moderatorName + ")";
        executeAutoBan(server, player.getGameProfile().name(), player.getUUID(), reason,
                "вышел во время проверки и получил авто-бан по HWID!");
    }

    public void tick(MinecraftServer server) {
        if (activeChecks.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, CheckSession> entry : activeChecks.entrySet()) {
            UUID uuid = entry.getKey();
            ServerPlayer target = server.getPlayerList().getPlayer(uuid);
            if (target == null) {
                continue;
            }
            CheckSession session = entry.getValue();
            if (session.remainingTicks > 0) {
                session.remainingTicks--;
                if (session.remainingTicks == 0 && !session.expiredNotified) {
                    session.expiredNotified = true;
                    if (session.moderatorUuid != null) {
                        ServerPlayer mod = server.getPlayerList().getPlayer(session.moderatorUuid);
                        if (mod != null) {
                            mod.sendSystemMessage(Component.literal(
                                    "[RegMD-AC] 3 минуты для игрока " + target.getGameProfile().name() + " истекли."
                            ).withStyle(ChatFormatting.RED));
                        }
                    }
                }
            }

            session.reminderTicks++;
            if (session.reminderTicks >= REMINDER_INTERVAL_TICKS) {
                session.reminderTicks = 0;
                sendWarningChat(target, session.moderatorName, session.details, session.discordUrl, session.remainingTicks / 20);
            }
        }
    }

    private static void clearModeratorHud(MinecraftServer server, UUID modUuid) {
        if (modUuid == null) {
            return;
        }
        ServerPlayer mod = server.getPlayerList().getPlayer(modUuid);
        if (mod != null) {
            ServerPlayNetworking.send(mod, new CheckNoticePayload(false, "", "", "", 0, true));
        }
    }

    private void executeAutoBan(MinecraftServer server, String playerName, UUID uuid, String reason, String opSuffix) {
        String banned = AuthManager.getInstance().banHwidByTarget(server, playerName, reason, "RegMD-AutoCheck");
        RegMdMod.LOGGER.warn("[RegMD-Check] {} {} (HWID-бан: {})",
                playerName, opSuffix, banned != null ? "ВЫДАН" : "HWID не найден");

        Component opNotice = Component.literal("[RegMD-AC ⚠] Игрок ")
                .withStyle(ChatFormatting.RED)
                .append(Component.literal(playerName).withStyle(ChatFormatting.YELLOW))
                .append(Component.literal(" " + opSuffix).withStyle(ChatFormatting.RED));

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!p.getUUID().equals(uuid) && Commands.LEVEL_GAMEMASTERS.check(p.permissions())) {
                p.sendSystemMessage(opNotice);
            }
        }
    }

    private static ParsedInput parseDiscordAndDetails(String raw) {
        if (raw == null || raw.isBlank()) {
            return new ParsedInput("", "Зайдите в голосовой канал для проверки.");
        }
        String[] tokens = raw.trim().split("\\s+");
        String discordUrl = "";
        StringBuilder details = new StringBuilder();
        for (String token : tokens) {
            String lower = token.toLowerCase(Locale.ROOT);
            if (discordUrl.isEmpty() && isDiscordLink(lower)) {
                discordUrl = token;
            } else {
                if (!details.isEmpty()) {
                    details.append(' ');
                }
                details.append(token);
            }
        }
        String finalDetails = details.isEmpty()
                ? (discordUrl.isEmpty() ? "Зайдите в голосовой канал для проверки." : "Перейдите в голосовой канал Discord.")
                : details.toString();
        return new ParsedInput(discordUrl, finalDetails);
    }

    private static boolean isDiscordLink(String lower) {
        return lower.startsWith("https://discord.gg/")
                || lower.startsWith("http://discord.gg/")
                || lower.startsWith("https://discord.com/")
                || lower.startsWith("https://discordapp.com/")
                || lower.startsWith("discord://");
    }

    private static void sendWarningChat(ServerPlayer target, String modName, String details, String discordUrl, int remainingSec) {
        int mins = Math.max(0, remainingSec) / 60;
        int secs = Math.max(0, remainingSec) % 60;
        String timeStr = String.format(Locale.US, "%02d:%02d", mins, secs);

        target.sendSystemMessage(Component.literal("========================================").withStyle(ChatFormatting.RED));
        target.sendSystemMessage(Component.literal("  ВЫ ВЫЗВАНЫ НА ПРОВЕРКУ! Осталось: " + timeStr).withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        target.sendSystemMessage(Component.literal("  Модератор: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(modName).withStyle(ChatFormatting.YELLOW)));
        target.sendSystemMessage(Component.literal("  Инструкция: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(details).withStyle(ChatFormatting.WHITE)));
        if (!discordUrl.isEmpty()) {
            try {
                Style linkStyle = Style.EMPTY
                        .withColor(ChatFormatting.AQUA)
                        .withUnderlined(true)
                        .withClickEvent(new ClickEvent.OpenUrl(URI.create(discordUrl)));
                target.sendSystemMessage(Component.literal("  Discord: ").withStyle(ChatFormatting.GRAY)
                        .append(Component.literal(discordUrl + " [НАЖМИТЕ ЧТОБЫ ВОЙТИ]").withStyle(linkStyle)));
            } catch (Exception ignored) {
            }
        }
        target.sendSystemMessage(Component.literal("  Выход или истечение 3 минут — БАН по железу (HWID)!").withStyle(ChatFormatting.GOLD));
        target.sendSystemMessage(Component.literal("========================================").withStyle(ChatFormatting.RED));
    }

    private record ParsedInput(String discordUrl, String details) {
    }

    private static final class CheckSession {
        final String moderatorName;
        final UUID moderatorUuid;
        final String details;
        final String discordUrl;
        int remainingTicks;
        int reminderTicks = 0;
        boolean expiredNotified = false;

        CheckSession(String moderatorName, UUID moderatorUuid, String details, String discordUrl, int remainingTicks) {
            this.moderatorName = moderatorName;
            this.moderatorUuid = moderatorUuid;
            this.details = details;
            this.discordUrl = discordUrl;
            this.remainingTicks = remainingTicks;
        }
    }
}
