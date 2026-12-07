package com.regmd.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * Client-side /regmd command for managing auto-authorization.
 */
public final class ClientAuthCommands {
    private ClientAuthCommands() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommandManager.literal("regmd")
                .then(ClientCommandManager.literal("auto")
                        .then(ClientCommandManager.literal("on").executes(ctx -> {
                            ClientAuthConfig.getInstance().setAutoAuthEnabled(true);
                            ctx.getSource().sendFeedback(Component.literal("[RegMD] Авто-авторизация включена.").withStyle(ChatFormatting.GREEN));
                            return 1;
                        }))
                        .then(ClientCommandManager.literal("off").executes(ctx -> {
                            ClientAuthConfig.getInstance().setAutoAuthEnabled(false);
                            ctx.getSource().sendFeedback(Component.literal("[RegMD] Авто-авторизация выключена.").withStyle(ChatFormatting.YELLOW));
                            return 1;
                        })))
                .then(ClientCommandManager.literal("setpassword")
                        .then(ClientCommandManager.argument("password", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    Minecraft client = ctx.getSource().getClient();
                                    String password = StringArgumentType.getString(ctx, "password").trim();
                                    String key = ClientAuthConfig.resolveCurrentServerKey(client);
                                    ClientAuthConfig.getInstance().setPassword(key, password);
                                    ctx.getSource().sendFeedback(Component.literal("[RegMD] Пароль для авто-входа сохранён.").withStyle(ChatFormatting.GREEN));
                                    return 1;
                                })))
                .then(ClientCommandManager.literal("clear").executes(ctx -> {
                    Minecraft client = ctx.getSource().getClient();
                    String key = ClientAuthConfig.resolveCurrentServerKey(client);
                    ClientAuthConfig.getInstance().clearPassword(key);
                    ctx.getSource().sendFeedback(Component.literal("[RegMD] Сохранённый пароль для этого сервера удалён.").withStyle(ChatFormatting.YELLOW));
                    return 1;
                }))
                .then(ClientCommandManager.literal("hwid").executes(ctx -> {
                    String hwid = ClientHwidProvider.getHwid();
                    ctx.getSource().sendFeedback(Component.literal("[RegMD] Ваш HWID (SHA-256): " + hwid).withStyle(ChatFormatting.AQUA));
                    return 1;
                }))
                .then(ClientCommandManager.literal("status").executes(ctx -> {
                    Minecraft client = ctx.getSource().getClient();
                    ClientAuthConfig config = ClientAuthConfig.getInstance();
                    String key = ClientAuthConfig.resolveCurrentServerKey(client);
                    boolean hasSaved = config.getPassword(key) != null;
                    ctx.getSource().sendFeedback(Component.literal(
                            "[RegMD] Авто-вход: " + (config.isAutoAuthEnabled() ? "ВКЛ" : "ВЫКЛ")
                                    + " | Пароль сохранён: " + (hasSaved ? "ДА" : "НЕТ")
                    ).withStyle(ChatFormatting.AQUA));
                    return 1;
                })));
    }
}
