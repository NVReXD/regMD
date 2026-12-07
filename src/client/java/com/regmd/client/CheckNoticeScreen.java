package com.regmd.client;

import net.minecraft.util.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.net.URI;
import java.util.Locale;

/**
 * Prominent popup notification shown when a player is summoned for a cheat check (/check),
 * featuring a live 3-minute countdown and a one-click Discord voice channel button.
 */
public class CheckNoticeScreen extends Screen {
    private final String moderatorName;
    private final String details;
    private final String discordUrl;
    private final long expiresAtMillis;
    private boolean linkOpened = false;

    private int boxX;
    private int boxY;
    private int boxW;
    private int boxH;

    public CheckNoticeScreen(String moderatorName, String details, String discordUrl, int remainingSeconds) {
        super(Component.literal("Вызов на проверку"));
        this.moderatorName = moderatorName;
        this.details = details;
        this.discordUrl = discordUrl != null ? discordUrl : "";
        this.expiresAtMillis = System.currentTimeMillis() + Math.max(0, remainingSeconds) * 1000L;
    }

    @Override
    protected void init() {
        boxW = Math.min(370, this.width - 24);
        boxH = discordUrl.isEmpty() ? 164 : 194;
        boxX = (this.width - boxW) / 2;
        boxY = (this.height - boxH) / 2;

        if (!discordUrl.isEmpty()) {
            addRenderableWidget(Button.builder(Component.literal("§bПерейти в Discord (Голосовой канал)"), b -> openDiscord())
                    .bounds(boxX + 30, boxY + boxH - 58, boxW - 60, 20)
                    .build());
        }

        addRenderableWidget(Button.builder(Component.literal("Понятно (свернуть в верхнюю панель)"), b -> onClose())
                .bounds(boxX + 30, boxY + boxH - 32, boxW - 60, 20)
                .build());
    }

    private void openDiscord() {
        try {
            Minecraft mc = Minecraft.getInstance();
            mc.keyboardHandler.setClipboard(discordUrl);
            Util.getPlatform().openUri(URI.create(discordUrl));
            linkOpened = true;
        } catch (Exception ignored) {
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fill(0, 0, this.width, this.height, 0x88000000);
        graphics.fill(boxX - 2, boxY - 2, boxX + boxW + 2, boxY + boxH + 2, 0xFFE53935);
        graphics.fill(boxX, boxY, boxX + boxW, boxY + boxH, 0xF51A1014);
        graphics.fill(boxX, boxY, boxX + boxW, boxY + 28, 0xFF5C141A);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);

        long remSec = Math.max(0L, (expiresAtMillis - System.currentTimeMillis() + 999L) / 1000L);
        String timeStr = String.format(Locale.US, "%02d:%02d", remSec / 60, remSec % 60);

        graphics.drawCenteredString(this.font, "§c§l⚠ ВЫ ВЫЗВАНЫ НА ПРОВЕРКУ! ⚠", boxX + boxW / 2, boxY + 10, 0xFFFFFFFF);
        graphics.drawCenteredString(this.font, "§7Модератор: §e" + moderatorName + "  §8|  §7Осталось: §c§l" + timeStr, boxX + boxW / 2, boxY + 38, 0xFFFFFFFF);

        String trimmedDetails = this.font.plainSubstrByWidth(details, boxW - 24);
        graphics.drawCenteredString(this.font, "§f" + trimmedDetails, boxX + boxW / 2, boxY + 56, 0xFFFFFFFF);

        graphics.drawCenteredString(this.font, "§6При выходе, отказе или истечении 3 минут", boxX + boxW / 2, boxY + 80, 0xFFFFCC00);
        graphics.drawCenteredString(this.font, "§c§lВЫ ПОЛУЧИТЕ БАН ПО ЖЕЛЕЗУ (HWID)!", boxX + boxW / 2, boxY + 94, 0xFFFF5555);

        if (!discordUrl.isEmpty()) {
            String linkStatus = linkOpened ? "§aСсылка открыта и скопирована в буфер!" : "§7" + this.font.plainSubstrByWidth(discordUrl, boxW - 30);
            graphics.drawCenteredString(this.font, linkStatus, boxX + boxW / 2, boxY + 114, 0xFFAAAAAA);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
