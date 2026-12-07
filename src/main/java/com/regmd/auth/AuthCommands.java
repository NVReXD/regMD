package com.regmd.auth;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;

/**
 * Registers /r (/register), /l (/login), and OP HWID ban commands (/hwidban, /hwidunban, /hwidbanlist).
 */
public final class AuthCommands {
    private AuthCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("r")
                .then(Commands.argument("password", StringArgumentType.greedyString())
                        .executes(AuthCommands::executeRegister)));

        dispatcher.register(Commands.literal("register")
                .then(Commands.argument("password", StringArgumentType.greedyString())
                        .executes(AuthCommands::executeRegister)));

        dispatcher.register(Commands.literal("l")
                .then(Commands.argument("password", StringArgumentType.greedyString())
                        .executes(AuthCommands::executeLogin)));

        dispatcher.register(Commands.literal("login")
                .then(Commands.argument("password", StringArgumentType.greedyString())
                        .executes(AuthCommands::executeLogin)));

        registerHwidBan(dispatcher, "hban");
        registerHwidBan(dispatcher, "hwidban");
        registerHwidUnban(dispatcher, "hunban");
        registerHwidUnban(dispatcher, "hwidunban");
        registerHwidBanList(dispatcher, "hbanlist");
        registerHwidBanList(dispatcher, "hwidbanlist");
    }

    private static void registerHwidBan(CommandDispatcher<CommandSourceStack> dispatcher, String literal) {
        dispatcher.register(Commands.literal(literal)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                        .executes(ctx -> executeHwidBan(ctx, StringArgumentType.getString(ctx, "player"), null))
                        .then(Commands.argument("reason", StringArgumentType.greedyString())
                                .executes(ctx -> executeHwidBan(
                                        ctx,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "reason")
                                )))));
    }

    private static void registerHwidUnban(CommandDispatcher<CommandSourceStack> dispatcher, String literal) {
        dispatcher.register(Commands.literal(literal)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("target", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                AuthManager.getInstance().getHwidBanStorage().listBans().stream()
                                        .map(HwidBanStorage.HwidBanRecord::primaryUsername)
                                        .filter(n -> n != null && !n.isBlank()),
                                builder
                        ))
                        .executes(AuthCommands::executeHwidUnban)));
    }

    private static void registerHwidBanList(CommandDispatcher<CommandSourceStack> dispatcher, String literal) {
        dispatcher.register(Commands.literal(literal)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(AuthCommands::executeHwidBanList));
    }

    private static int executeHwidBan(CommandContext<CommandSourceStack> ctx, String playerName, String reason) {
        String bannedBy = ctx.getSource().getTextName();
        String resolved = AuthManager.getInstance().banHwidByTarget(ctx.getSource().getServer(), playerName, reason, bannedBy);
        if (resolved == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Не найден HWID для игрока '" + playerName + "'."));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[RegMD] Игрок " + resolved + " забанен по железу (HWID)."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int executeHwidUnban(CommandContext<CommandSourceStack> ctx) {
        String target = StringArgumentType.getString(ctx, "target");
        HwidBanStorage.HwidBanRecord removed = AuthManager.getInstance().getHwidBanStorage().unban(target);
        if (removed == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Бан по HWID для '" + target + "' не найден."));
            return 0;
        }
        String names = (removed.caughtUsernames() != null && !removed.caughtUsernames().isEmpty())
                ? String.join(", ", removed.caughtUsernames())
                : removed.primaryUsername();
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[RegMD] Снят HWID-бан со всех ников (" + names + ") [" + removed.hwid().substring(0, 12) + "...]."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int executeHwidBanList(CommandContext<CommandSourceStack> ctx) {
        Collection<HwidBanStorage.HwidBanRecord> bans = AuthManager.getInstance().getHwidBanStorage().listBans();
        if (bans.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("[RegMD] Список HWID-банов пуст.").withStyle(ChatFormatting.YELLOW), false);
            return 1;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("[RegMD] Активные HWID-баны (" + bans.size() + "):").withStyle(ChatFormatting.GOLD), false);
        for (HwidBanStorage.HwidBanRecord ban : bans) {
            String shortHwid = ban.hwid().length() > 12 ? ban.hwid().substring(0, 12) + "..." : ban.hwid();
            String names = (ban.caughtUsernames() != null && !ban.caughtUsernames().isEmpty())
                    ? String.join(", ", ban.caughtUsernames())
                    : ban.primaryUsername();
            ctx.getSource().sendSuccess(() -> Component.literal(
                    " - [" + names + "] (" + shortHwid + ") | Причина: " + ban.reason()
            ).withStyle(ChatFormatting.RED), false);
        }
        return 1;
    }

    private static int executeRegister(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return 0;
        }
        String password = StringArgumentType.getString(ctx, "password").trim();
        return AuthManager.getInstance().register(player, password) ? 1 : 0;
    }

    private static int executeLogin(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            return 0;
        }
        String password = StringArgumentType.getString(ctx, "password").trim();
        return AuthManager.getInstance().login(player, password, false) ? 1 : 0;
    }
}
