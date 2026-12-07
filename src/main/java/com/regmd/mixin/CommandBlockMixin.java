package com.regmd.mixin;

import com.mojang.brigadier.ParseResults;
import com.regmd.RegMdMod;
import com.regmd.auth.AuthManager;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Locale;
import java.util.Set;

/**
 * Blocks all commands except /r, /register, /l, /login for unauthenticated players
 * (prevents OP impersonation on offline-mode servers before login).
 */
@Mixin(Commands.class)
public class CommandBlockMixin {
    private static final Set<String> ALLOWED_UNAUTH_COMMANDS = Set.of("r", "register", "l", "login");

    @Inject(method = "performCommand", at = @At("HEAD"), cancellable = true)
    private void regmd$blockCommandsBeforeAuth(ParseResults<CommandSourceStack> parseResults, String command, CallbackInfo ci) {
        ServerPlayer player = parseResults.getContext().getSource().getPlayer();
        if (player == null || AuthManager.getInstance().isAuthenticated(player.getUUID())) {
            return;
        }

        String trimmed = command.startsWith("/") ? command.substring(1).trim() : command.trim();
        int spaceIdx = trimmed.indexOf(' ');
        String root = (spaceIdx == -1 ? trimmed : trimmed.substring(0, spaceIdx)).toLowerCase(Locale.ROOT);

        if (!ALLOWED_UNAUTH_COMMANDS.contains(root)) {
            if (Commands.LEVEL_GAMEMASTERS.check(player.permissions())) {
                RegMdMod.LOGGER.warn(
                        "[RegMD-Security] Неавторизованный игрок {} (OP) попытался выполнить команду /{}",
                        player.getGameProfile().name(), trimmed
                );
            }
            player.sendSystemMessage(Component.literal(
                    "[RegMD] Команды заблокированы до авторизации! Введите /r <пароль> или /l <пароль>."
            ).withStyle(ChatFormatting.RED));
            ci.cancel();
        }
    }
}
