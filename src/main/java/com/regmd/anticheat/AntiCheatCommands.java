package com.regmd.anticheat;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Registers OP/server anti-cheat commands: /ac mods <player> and /ac alerts (alias /anticheat).
 */
public final class AntiCheatCommands {
    private AntiCheatCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        registerRoot(dispatcher, "ac");
        registerRoot(dispatcher, "anticheat");
        registerCheck(dispatcher, "check");
        registerCheck(dispatcher, "proverka");

        dispatcher.register(Commands.literal("uncheck")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                        .executes(AntiCheatCommands::executeUncheck)));
    }

    private static void registerCheck(CommandDispatcher<CommandSourceStack> dispatcher, String literal) {
        dispatcher.register(Commands.literal(literal)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                        .executes(ctx -> executeCheck(ctx, StringArgumentType.getString(ctx, "player"), null))
                        .then(Commands.argument("details", StringArgumentType.greedyString())
                                .executes(ctx -> executeCheck(
                                        ctx,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "details")
                                )))));
    }

    private static void registerRoot(CommandDispatcher<CommandSourceStack> dispatcher, String literal) {
        dispatcher.register(Commands.literal(literal)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("mods")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                                .executes(AntiCheatCommands::executeMods)))
                .then(Commands.literal("alerts")
                        .executes(AntiCheatCommands::executeAlerts))
                .then(Commands.literal("clear")
                        .then(Commands.argument("player", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                                .executes(AntiCheatCommands::executeClear))));
    }

    private static int executeMods(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        ServerPlayer target = ctx.getSource().getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD-AC] Игрок '" + playerName + "' не в сети."));
            return 0;
        }
        AntiCheatManager.getInstance().requestModList(ctx.getSource(), target);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[RegMD-AC] Запрос списка модов (SHA-256) отправлен игроку " + target.getGameProfile().name() + "..."
        ).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    private static int executeAlerts(CommandContext<CommandSourceStack> ctx) {
        List<AntiCheatStorage.SuspiciousAlert> alerts = AntiCheatManager.getInstance().getStorage().getRecentAlerts();
        if (alerts.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("[RegMD-AC] Подозрительных классов не зафиксировано.").withStyle(ChatFormatting.GREEN), false);
            return 1;
        }
        int start = Math.max(0, alerts.size() - 15);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[RegMD-AC] Последние срабатывания (" + (alerts.size() - start) + " из " + alerts.size() + "):"
        ).withStyle(ChatFormatting.GOLD), false);
        for (int i = start; i < alerts.size(); i++) {
            AntiCheatStorage.SuspiciousAlert alert = alerts.get(i);
            ctx.getSource().sendSuccess(() -> Component.literal(
                    " - " + alert.playerName + ": " + String.join(", ", alert.findings)
            ).withStyle(ChatFormatting.RED), false);
        }
        return 1;
    }

    private static int executeClear(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        AntiCheatStorage.ClearResult res = AntiCheatManager.getInstance().getStorage().clearPlayerData(playerName);
        if (res.deletedFiles() == 0 && res.removedAlerts() == 0) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[RegMD-AC] Для игрока '" + playerName + "' не найдено логов или дампов."
            ).withStyle(ChatFormatting.YELLOW), false);
            return 1;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[RegMD-AC] Очищено для " + playerName + ": файлов = " + res.deletedFiles()
                        + ", алертов = " + res.removedAlerts() + "."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int executeCheck(CommandContext<CommandSourceStack> ctx, String playerName, String details) {
        ServerPlayer target = ctx.getSource().getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD-AC] Игрок '" + playerName + "' не в сети."));
            return 0;
        }
        CheckManager.getInstance().startCheck(ctx.getSource().getServer(), ctx.getSource(), target, details);
        return 1;
    }

    private static int executeUncheck(CommandContext<CommandSourceStack> ctx) {
        String playerName = StringArgumentType.getString(ctx, "player");
        ServerPlayer target = ctx.getSource().getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD-AC] Игрок '" + playerName + "' не в сети."));
            return 0;
        }
        CheckManager.getInstance().stopCheck(ctx.getSource().getServer(), ctx.getSource(), target);
        return 1;
    }
}
