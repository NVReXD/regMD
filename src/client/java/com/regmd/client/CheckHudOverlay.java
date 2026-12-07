package com.regmd.client;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.Locale;

/**
 * Persistent top-center HUD warning banner with live 3-minute countdown while under a cheat check.
 */
public final class CheckHudOverlay {
    private static volatile boolean active = false;
    private static volatile boolean isModerator = false;
    private static volatile String displayName = "";
    private static volatile String details = "";
    private static volatile String discordUrl = "";
    private static volatile long expiresAtMillis = 0L;

    private CheckHudOverlay() {
    }

    public static void setState(boolean isActive, String name, String info, String dcUrl, int remainingSeconds, boolean moderatorMode) {
        active = isActive;
        isModerator = moderatorMode;
        displayName = name != null ? name : "";
        details = info != null ? info : "";
        discordUrl = dcUrl != null ? dcUrl : "";
        expiresAtMillis = System.currentTimeMillis() + Math.max(0, remainingSeconds) * 1000L;
    }

    public static void reset() {
        active = false;
        isModerator = false;
        displayName = "";
        details = "";
        discordUrl = "";
        expiresAtMillis = 0L;
    }

    public static void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        if (!active) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui) {
            return;
        }
        Font font = mc.font;
        int w = mc.getWindow().getGuiScaledWidth();
        int boxW = Math.min(370, w - 20);
        int x = (w - boxW) / 2;
        int y = 6;

        long remSec = Math.max(0L, (expiresAtMillis - System.currentTimeMillis() + 999L) / 1000L);
        String timeStr = String.format(Locale.US, "%02d:%02d", remSec / 60, remSec % 60);

        if (isModerator) {
            graphics.fill(x - 1, y - 1, x + boxW + 1, y + 32, 0xFF4C8ED9);
            graphics.fill(x, y, x + boxW, y + 31, 0xDD121824);
            graphics.drawCenteredString(font, "§b§lПроверка игрока §e" + displayName + " §8| §bОсталось: §e" + timeStr, w / 2, y + 5, 0xFFFFFFFF);
            String line2 = font.plainSubstrByWidth("Завершить: /uncheck " + displayName + " | Выход игрока = авто-HWID бан", boxW - 16);
            graphics.drawCenteredString(font, "§7" + line2, w / 2, y + 18, 0xFFAAAAAA);
            return;
        }

        graphics.fill(x - 1, y - 1, x + boxW + 1, y + 32, 0xFFE53935);
        graphics.fill(x, y, x + boxW, y + 31, 0xDD1A0D10);

        graphics.drawCenteredString(font, "§c§l⚠ ПРОВЕРКА (§e" + displayName + "§c§l) | §e" + timeStr + " §c§l— НЕ ВЫХОДИТЕ! ⚠", w / 2, y + 5, 0xFFFFFFFF);
        String sub = !discordUrl.isEmpty() ? ("Discord: " + discordUrl) : (details + " | Выход = HWID БАН");
        String line2 = font.plainSubstrByWidth(sub, boxW - 16);
        graphics.drawCenteredString(font, !discordUrl.isEmpty() ? "§b" + line2 : "§6" + line2, w / 2, y + 18, 0xFFFFCC00);
    }
}
