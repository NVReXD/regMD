package com.regmd.admin;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers OP commands: /prefix, /nickcolor, /vanish (/v).
 */
public final class AdminCommands {
    private AdminCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("prefix")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                        .then(Commands.literal("clear")
                                .executes(ctx -> executeSetPrefix(ctx, StringArgumentType.getString(ctx, "player"), "")))
                        .then(Commands.argument("prefix", StringArgumentType.greedyString())
                                .executes(ctx -> executeSetPrefix(
                                        ctx,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "prefix")
                                )))));

        dispatcher.register(Commands.literal("nickcolor")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                        .then(Commands.literal("clear")
                                .executes(ctx -> executeSetNickColor(ctx, StringArgumentType.getString(ctx, "player"), "")))
                        .then(Commands.argument("color", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
                                        new String[]{"red", "gold", "yellow", "green", "aqua", "blue", "light_purple", "white", "gray"},
                                        builder
                                ))
                                .executes(ctx -> executeSetNickColor(
                                        ctx,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "color")
                                )))));

        registerVanish(dispatcher, "vanish");
        registerVanish(dispatcher, "v");

        dispatcher.register(Commands.literal("adm")
                .requires(Commands.hasPermission(Commands.LEVEL_OWNERS))
                .executes(AdminCommands::executeAdm));
    }

    private static int executeAdm(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Команда /adm доступна только игроку с OP 4 уровня."));
            return 0;
        }
        AdminManager.getInstance().sendDashboard(ctx.getSource().getServer(), player);
        return 1;
    }

    private static void registerVanish(CommandDispatcher<CommandSourceStack> dispatcher, String literal) {
        dispatcher.register(Commands.literal(literal)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(AdminCommands::executeVanishSelf)
                .then(Commands.argument("player", StringArgumentType.word())
                        .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(ctx.getSource().getOnlinePlayerNames(), builder))
                        .executes(ctx -> executeVanishToggleTarget(ctx, StringArgumentType.getString(ctx, "player")))
                        .then(Commands.literal("off")
                                .executes(ctx -> executeVanishSetTarget(ctx, StringArgumentType.getString(ctx, "player"), false, true)))
                        .then(Commands.argument("hideInTab", IntegerArgumentType.integer(0, 1))
                                .executes(ctx -> executeVanishSetTarget(
                                        ctx,
                                        StringArgumentType.getString(ctx, "player"),
                                        true,
                                        IntegerArgumentType.getInteger(ctx, "hideInTab") == 1
                                )))));
    }

    private static int executeSetPrefix(CommandContext<CommandSourceStack> ctx, String playerName, String prefix) {
        ServerPlayer target = ctx.getSource().getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Игрок '" + playerName + "' должен быть в сети."));
            return 0;
        }
        AdminManager.getInstance().setPrefix(ctx.getSource().getServer(), target.getUUID(), prefix);
        if (prefix.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("[RegMD] Префикс игрока " + target.getGameProfile().name() + " очищен.")
                    .withStyle(ChatFormatting.YELLOW), true);
        } else {
            ctx.getSource().sendSuccess(() -> Component.literal("[RegMD] Префикс для " + target.getGameProfile().name() + " установлен: ")
                    .withStyle(ChatFormatting.GREEN)
                    .append(TextFormatUtil.parseLegacyColors(prefix)), true);
        }
        return 1;
    }

    private static int executeSetNickColor(CommandContext<CommandSourceStack> ctx, String playerName, String color) {
        ServerPlayer target = ctx.getSource().getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Игрок '" + playerName + "' должен быть в сети."));
            return 0;
        }
        AdminManager.getInstance().setNickColor(ctx.getSource().getServer(), target.getUUID(), color);
        if (color.isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("[RegMD] Цвет ника игрока " + target.getGameProfile().name() + " сброшен.")
                    .withStyle(ChatFormatting.YELLOW), true);
        } else {
            ctx.getSource().sendSuccess(() -> Component.literal("[RegMD] Цвет ника для " + target.getGameProfile().name() + " установлен: " + color)
                    .withStyle(ChatFormatting.GREEN), true);
        }
        return 1;
    }

    private static int executeVanishSelf(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Укажите ник: /vanish <ник> <0|1|off>"));
            return 0;
        }
        AdminManager.getInstance().toggleVanish(ctx.getSource().getServer(), player);
        return 1;
    }

    private static int executeVanishToggleTarget(CommandContext<CommandSourceStack> ctx, String playerName) {
        ServerPlayer target = ctx.getSource().getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Игрок '" + playerName + "' не в сети."));
            return 0;
        }
        boolean nowVanished = AdminManager.getInstance().toggleVanish(ctx.getSource().getServer(), target);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[RegMD] Ваниш для " + target.getGameProfile().name() + ": " + (nowVanished ? "ВКЛ (скрыт в Tab)" : "ВЫКЛ")
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int executeVanishSetTarget(CommandContext<CommandSourceStack> ctx, String playerName, boolean vanished, boolean hideInTab) {
        ServerPlayer target = ctx.getSource().getServer().getPlayerList().getPlayerByName(playerName);
        if (target == null) {
            ctx.getSource().sendFailure(Component.literal("[RegMD] Игрок '" + playerName + "' не в сети."));
            return 0;
        }
        AdminManager.getInstance().setVanished(ctx.getSource().getServer(), target, vanished, hideInTab);
        String state = !vanished ? "ВЫКЛ" : (hideInTab ? "ВКЛ (скрыт в Tab)" : "ВКЛ (виден в Tab)");
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[RegMD] Ваниш для " + target.getGameProfile().name() + ": " + state
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }
}
