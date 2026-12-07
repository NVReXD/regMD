package com.regmd.client;

import com.regmd.network.AdminActionPayload;
import com.regmd.network.AdminDashboardPayload;
import com.regmd.network.AdminModInspectPayload;
import com.regmd.network.ModListChunkPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Tabbed /adm Control Panel screen (Variant 2) for OP level 4 administrators,
 * with flat dark UI styling, zero blur overhead, and an in-GUI mod/suspicious inspector.
 */
public class AdminDashboardScreen extends Screen {
    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());
    private static final String[] COLOR_OPTIONS = {
            "", "red", "gold", "yellow", "green", "aqua", "blue", "light_purple", "white", "gray"
    };
    private static final int ROWS_PER_PAGE = 5;
    private static final int INSPECT_ROWS_PER_PAGE = 6;

    private AdminDashboardPayload data;
    private AdminModInspectPayload inspectData = null;
    private int inspectTab = 0; // 0 = mods/packs, 1 = findings

    private int activeTab = 0;
    private int pageOffset = 0;

    private int selectedPlayerIndex = 0;
    private int colorIndex = 0;
    private EditBox prefixBox;
    private EditBox banReasonBox;

    private int panelX;
    private int panelY;
    private int panelW;
    private int panelH;

    public AdminDashboardScreen(AdminDashboardPayload data) {
        super(Component.literal("RegMD Control Panel"));
        this.data = data;
    }

    public void updateData(AdminDashboardPayload newData) {
        this.data = newData;
        if (selectedPlayerIndex >= data.players().size()) {
            selectedPlayerIndex = 0;
        }
        rebuildWidgets();
    }

    public void openInspector(AdminModInspectPayload inspectPayload) {
        this.inspectData = inspectPayload;
        this.inspectTab = 0;
        this.pageOffset = 0;
        rebuildWidgets();
    }

    @Override
    protected void init() {
        panelW = Math.min(470, this.width - 20);
        panelH = Math.min(286, this.height - 20);
        panelX = (this.width - panelW) / 2;
        panelY = (this.height - panelH) / 2;

        if (inspectData != null) {
            initInspector();
            return;
        }

        // Top-right Refresh & Close
        addRenderableWidget(new FlatButton(panelX + panelW - 50, panelY + 5, 20, 17, "↻", BtnStyle.NORMAL,
                b -> sendAction("REFRESH", "", "", "")));
        addRenderableWidget(new FlatButton(panelX + panelW - 26, panelY + 5, 20, 17, "✕", BtnStyle.DANGER,
                b -> onClose()));

        // 4 Tabs
        int tabY = panelY + 30;
        int tabW = (panelW - 26) / 4;
        String[] tabNames = {
                "Игроки (" + data.players().size() + ")",
                "Анти-чит (" + data.alerts().size() + ")",
                "HWID-баны (" + data.bans().size() + ")",
                "Ваниш и Профиль"
        };
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            addRenderableWidget(new FlatButton(
                    panelX + 10 + i * (tabW + 2), tabY, tabW, 19,
                    tabNames[i],
                    i == activeTab ? BtnStyle.ACTIVE : BtnStyle.NORMAL,
                    b -> {
                        activeTab = idx;
                        pageOffset = 0;
                        rebuildWidgets();
                    }
            ));
        }

        int contentY = panelY + 56;
        switch (activeTab) {
            case 0 -> initPlayersTab(contentY);
            case 1 -> initAlertsTab(contentY);
            case 2 -> initBansTab(contentY);
            case 3 -> initProfileTab(contentY);
        }
    }

    private void initInspector() {
        addRenderableWidget(new FlatButton(panelX + 8, panelY + 5, 58, 17, "← Назад", BtnStyle.NORMAL, b -> {
            inspectData = null;
            pageOffset = 0;
            rebuildWidgets();
        }));
        addRenderableWidget(new FlatButton(panelX + panelW - 26, panelY + 5, 20, 17, "✕", BtnStyle.DANGER,
                b -> onClose()));

        int tabY = panelY + 30;
        int tabW = (panelW - 24) / 2;
        addRenderableWidget(new FlatButton(panelX + 10, tabY, tabW, 19,
                "Моды / Паки (" + inspectData.entries().size() + ")",
                inspectTab == 0 ? BtnStyle.ACTIVE : BtnStyle.NORMAL,
                b -> {
                    inspectTab = 0;
                    pageOffset = 0;
                    rebuildWidgets();
                }));
        addRenderableWidget(new FlatButton(panelX + 14 + tabW, tabY, tabW, 19,
                "Детекты (" + inspectData.findings().size() + ")",
                inspectTab == 1 ? BtnStyle.ACTIVE : BtnStyle.NORMAL,
                b -> {
                    inspectTab = 1;
                    pageOffset = 0;
                    rebuildWidgets();
                }));

        int total = inspectTab == 0 ? inspectData.entries().size() : inspectData.findings().size();
        addPaginationButtons(total, INSPECT_ROWS_PER_PAGE);
    }

    private void initPlayersTab(int y) {
        List<AdminDashboardPayload.PlayerRow> list = data.players();
        int maxStart = Math.max(0, list.size() - ROWS_PER_PAGE);
        pageOffset = Math.min(pageOffset, maxStart);
        int end = Math.min(list.size(), pageOffset + ROWS_PER_PAGE);

        for (int i = pageOffset; i < end; i++) {
            int rowY = y + (i - pageOffset) * 35;
            AdminDashboardPayload.PlayerRow row = list.get(i);
            final int playerIdx = i;

            addRenderableWidget(new FlatButton(panelX + panelW - 158, rowY + 4, 44, 20, "Моды", BtnStyle.PRIMARY, b ->
                    sendAction("MOD_DUMP", row.name(), "", "")));

            addRenderableWidget(new FlatButton(panelX + panelW - 110, rowY + 4, 48, 20,
                    row.vanished() ? "V:ВКЛ" : "V:ВЫКЛ",
                    row.vanished() ? BtnStyle.SUCCESS : BtnStyle.NORMAL,
                    b -> sendAction("SET_VANISH", row.name(), row.vanished() ? "0" : "1", "1")));

            addRenderableWidget(new FlatButton(panelX + panelW - 58, rowY + 4, 44, 20, "Упр.", BtnStyle.NORMAL, b -> {
                selectedPlayerIndex = playerIdx;
                activeTab = 3;
                rebuildWidgets();
            }));
        }

        addPaginationButtons(list.size(), ROWS_PER_PAGE);
    }

    private void initAlertsTab(int y) {
        List<AdminDashboardPayload.AlertRow> list = data.alerts();
        int maxStart = Math.max(0, list.size() - ROWS_PER_PAGE);
        pageOffset = Math.min(pageOffset, maxStart);
        int end = Math.min(list.size(), pageOffset + ROWS_PER_PAGE);

        for (int i = pageOffset; i < end; i++) {
            int rowY = y + (i - pageOffset) * 35;
            AdminDashboardPayload.AlertRow row = list.get(i);
            addRenderableWidget(new FlatButton(panelX + panelW - 74, rowY + 4, 60, 20, "Очистить", BtnStyle.NORMAL, b ->
                    sendAction("CLEAR_ALERTS", row.playerName(), "", "")));
        }

        addPaginationButtons(list.size(), ROWS_PER_PAGE);
    }

    private void initBansTab(int y) {
        List<AdminDashboardPayload.BanRow> list = data.bans();
        int maxStart = Math.max(0, list.size() - ROWS_PER_PAGE);
        pageOffset = Math.min(pageOffset, maxStart);
        int end = Math.min(list.size(), pageOffset + ROWS_PER_PAGE);

        for (int i = pageOffset; i < end; i++) {
            int rowY = y + (i - pageOffset) * 35;
            AdminDashboardPayload.BanRow row = list.get(i);
            addRenderableWidget(new FlatButton(panelX + panelW - 82, rowY + 4, 68, 20, "Разбанить", BtnStyle.SUCCESS, b ->
                    sendAction("UNBAN_HWID", row.fullHwid(), "", "")));
        }

        addPaginationButtons(list.size(), ROWS_PER_PAGE);
    }

    private void initProfileTab(int y) {
        int btnW = (panelW - 32) / 3;
        addRenderableWidget(new FlatButton(panelX + 12, y + 14, btnW, 20, "Ваниш + Скрыть Tab (1)", BtnStyle.PRIMARY, b ->
                sendAction("SET_VANISH", "", "1", "1")));
        addRenderableWidget(new FlatButton(panelX + 16 + btnW, y + 14, btnW, 20, "Ваниш + Виден Tab (0)", BtnStyle.NORMAL, b ->
                sendAction("SET_VANISH", "", "1", "0")));
        addRenderableWidget(new FlatButton(panelX + 20 + btnW * 2, y + 14, btnW, 20, "Ваниш ВЫКЛ", BtnStyle.NORMAL, b ->
                sendAction("SET_VANISH", "", "0", "1")));

        if (data.players().isEmpty()) {
            return;
        }
        AdminDashboardPayload.PlayerRow target = data.players().get(Math.min(selectedPlayerIndex, data.players().size() - 1));

        addRenderableWidget(new FlatButton(panelX + 12, y + 50, 175, 20, "Игрок: " + target.name() + " ▾", BtnStyle.ACTIVE, b -> {
            selectedPlayerIndex = (selectedPlayerIndex + 1) % data.players().size();
            rebuildWidgets();
        }));

        addRenderableWidget(new FlatButton(panelX + 193, y + 50, 100, 20, "На проверку", BtnStyle.PRIMARY, b ->
                sendAction("START_CHECK", target.name(), banReasonBox != null ? banReasonBox.getValue() : "", "")));

        addRenderableWidget(new FlatButton(panelX + 298, y + 50, 100, 20, "Снять проверку", BtnStyle.NORMAL, b ->
                sendAction("STOP_CHECK", target.name(), "", "")));

        prefixBox = new EditBox(this.font, panelX + 12, y + 86, 155, 20, Component.literal("Префикс"));
        prefixBox.setMaxLength(64);
        prefixBox.setValue(target.prefix());
        addRenderableWidget(prefixBox);

        String currentColor = COLOR_OPTIONS[colorIndex % COLOR_OPTIONS.length];
        if (!target.nickColor().isEmpty() && colorIndex == 0) {
            currentColor = target.nickColor();
        }
        final String chosenColor = currentColor;
        addRenderableWidget(new FlatButton(panelX + 172, y + 86, 118, 20,
                "Цвет: " + (chosenColor.isEmpty() ? "сброс" : chosenColor), BtnStyle.NORMAL, b -> {
            colorIndex = (colorIndex + 1) % COLOR_OPTIONS.length;
            rebuildWidgets();
        }));

        addRenderableWidget(new FlatButton(panelX + 295, y + 86, 82, 20, "Применить", BtnStyle.SUCCESS, b ->
                sendAction("SET_PROFILE", target.name(), prefixBox.getValue(), chosenColor)));

        banReasonBox = new EditBox(this.font, panelX + 12, y + 126, 265, 20, Component.literal("Причина / Discord"));
        banReasonBox.setMaxLength(200);
        banReasonBox.setHint(Component.literal("Причина HWID-бана или ссылка Discord..."));
        addRenderableWidget(banReasonBox);

        addRenderableWidget(new FlatButton(panelX + 283, y + 126, 120, 20, "/hban по железу", BtnStyle.DANGER, b ->
                sendAction("BAN_HWID", target.name(), banReasonBox.getValue(), "")));
    }

    private void addPaginationButtons(int totalItems, int perPage) {
        if (totalItems <= perPage) {
            return;
        }
        int bottomY = panelY + panelH - 25;
        addRenderableWidget(new FlatButton(panelX + panelW - 52, bottomY, 20, 18, "▲", BtnStyle.NORMAL, b -> {
            pageOffset = Math.max(0, pageOffset - 1);
            rebuildWidgets();
        }));
        addRenderableWidget(new FlatButton(panelX + panelW - 28, bottomY, 20, 18, "▼", BtnStyle.NORMAL, b -> {
            pageOffset = Math.min(Math.max(0, totalItems - perPage), pageOffset + 1);
            rebuildWidgets();
        }));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int total = 0;
        int perPage = ROWS_PER_PAGE;
        if (inspectData != null) {
            total = inspectTab == 0 ? inspectData.entries().size() : inspectData.findings().size();
            perPage = INSPECT_ROWS_PER_PAGE;
        } else if (activeTab == 0) {
            total = data.players().size();
        } else if (activeTab == 1) {
            total = data.alerts().size();
        } else if (activeTab == 2) {
            total = data.bans().size();
        }
        if (total > perPage) {
            if (scrollY < 0) {
                pageOffset = Math.min(total - perPage, pageOffset + 1);
            } else if (scrollY > 0) {
                pageOffset = Math.max(0, pageOffset - 1);
            }
            rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void sendAction(String action, String target, String arg1, String arg2) {
        if (ClientPlayNetworking.canSend(AdminActionPayload.TYPE)) {
            ClientPlayNetworking.send(new AdminActionPayload(action, target, arg1, arg2));
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        super.render(graphics, mouseX, mouseY, delta);

        if (inspectData != null) {
            graphics.drawString(this.font, "§lИнспектор: §b" + inspectData.playerName(), panelX + 74, panelY + 9, 0xFFFFFFFF);
            renderInspectorRows(graphics, panelY + 56);
            return;
        }

        graphics.drawString(this.font, "§lRegMD Control Panel §7[OP 4]", panelX + 10, panelY + 9, 0xFFFFFFFF);
        String stats = String.format(Locale.US, "§aTPS %.1f §8| §bMSPT %.1fms", data.tps(), data.mspt());
        graphics.drawString(this.font, stats, panelX + panelW - 195, panelY + 9, 0xFFFFFFFF);

        int contentY = panelY + 56;
        switch (activeTab) {
            case 0 -> renderPlayersRows(graphics, contentY);
            case 1 -> renderAlertsRows(graphics, contentY);
            case 2 -> renderBansRows(graphics, contentY);
            case 3 -> renderProfileLabels(graphics, contentY);
        }
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        // Lightweight dark dim without vanilla Gaussian blur so FPS stays high (~700+)
        graphics.fill(0, 0, this.width, this.height, 0x66000000);
        graphics.fill(panelX - 1, panelY - 1, panelX + panelW + 1, panelY + panelH + 1, 0xFF2D3648);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + panelH, 0xF2121620);
        graphics.fill(panelX, panelY, panelX + panelW, panelY + 26, 0xFF1A202E);
        graphics.fill(panelX, panelY + 26, panelX + panelW, panelY + 27, 0xFF2D3648);
    }

    private void renderInspectorRows(GuiGraphics graphics, int y) {
        if (inspectTab == 0) {
            List<ModListChunkPayload.ModEntry> list = inspectData.entries();
            int end = Math.min(list.size(), pageOffset + INSPECT_ROWS_PER_PAGE);
            for (int i = pageOffset; i < end; i++) {
                int rowY = y + (i - pageOffset) * 32;
                graphics.fill(panelX + 10, rowY, panelX + panelW - 10, rowY + 28, 0xCC1B2230);
                ModListChunkPayload.ModEntry e = list.get(i);
                String tag = "resourcepack".equals(e.modId()) ? "§e[RP] " : ("shaderpack".equals(e.modId()) ? "§d[SP] " : "§b[MOD] ");
                String title = this.font.plainSubstrByWidth(e.modName() + " (" + e.version() + ")", panelW - 90);
                graphics.drawString(this.font, tag + "§f" + title, panelX + 16, rowY + 4, 0xFFFFFFFF);
                String shortHash = e.sha256().length() > 16 ? e.sha256().substring(0, 16) + "..." : e.sha256();
                String sub = this.font.plainSubstrByWidth(e.fileName() + " | sha256: " + shortHash, panelW - 32);
                graphics.drawString(this.font, "§7" + sub, panelX + 16, rowY + 15, 0xFFAAAAAA);
            }
        } else {
            List<String> list = inspectData.findings();
            if (list.isEmpty()) {
                graphics.drawString(this.font, "§aПодозрительных классов и паков не найдено.", panelX + 14, y + 10, 0xFFAAAAAA);
                return;
            }
            int end = Math.min(list.size(), pageOffset + INSPECT_ROWS_PER_PAGE);
            for (int i = pageOffset; i < end; i++) {
                int rowY = y + (i - pageOffset) * 32;
                graphics.fill(panelX + 10, rowY, panelX + panelW - 10, rowY + 28, 0xCC2A1A20);
                String line = this.font.plainSubstrByWidth(list.get(i), panelW - 32);
                graphics.drawString(this.font, "§c⚠ §f" + line, panelX + 16, rowY + 10, 0xFFFFFFFF);
            }
        }
    }

    private void renderPlayersRows(GuiGraphics graphics, int y) {
        List<AdminDashboardPayload.PlayerRow> list = data.players();
        int end = Math.min(list.size(), pageOffset + ROWS_PER_PAGE);
        for (int i = pageOffset; i < end; i++) {
            int rowY = y + (i - pageOffset) * 35;
            graphics.fill(panelX + 10, rowY, panelX + panelW - 10, rowY + 29, 0xCC1B2230);
            AdminDashboardPayload.PlayerRow r = list.get(i);
            String warn = r.alertCount() > 0 ? " §e⚠" + r.alertCount() : "";
            String van = r.vanished() ? " §7[V]" : "";
            graphics.drawString(this.font, r.name() + van + warn, panelX + 16, rowY + 5, 0xFFFFFFFF);
            graphics.drawString(this.font, "§7Ping: §a" + r.ping() + "ms §8| §7HWID: " + r.hwidShort(), panelX + 16, rowY + 16, 0xFFAAAAAA);
        }
    }

    private void renderAlertsRows(GuiGraphics graphics, int y) {
        List<AdminDashboardPayload.AlertRow> list = data.alerts();
        if (list.isEmpty()) {
            graphics.drawString(this.font, "§aПодозрительных срабатываний нет.", panelX + 14, y + 10, 0xFFAAAAAA);
            return;
        }
        int end = Math.min(list.size(), pageOffset + ROWS_PER_PAGE);
        for (int i = pageOffset; i < end; i++) {
            int rowY = y + (i - pageOffset) * 35;
            graphics.fill(panelX + 10, rowY, panelX + panelW - 10, rowY + 29, 0xCC2B1C21);
            AdminDashboardPayload.AlertRow a = list.get(i);
            String t = TIME_FMT.format(Instant.ofEpochMilli(a.timestamp()));
            graphics.drawString(this.font, "§e" + a.playerName() + " §7(" + t + ", " + a.totalFindings() + ")", panelX + 16, rowY + 5, 0xFFFFFFFF);
            String shortPrev = this.font.plainSubstrByWidth(a.preview(), panelW - 105);
            graphics.drawString(this.font, "§7" + shortPrev, panelX + 16, rowY + 16, 0xFFAAAAAA);
        }
    }

    private void renderBansRows(GuiGraphics graphics, int y) {
        List<AdminDashboardPayload.BanRow> list = data.bans();
        if (list.isEmpty()) {
            graphics.drawString(this.font, "§7Список HWID-банов пуст.", panelX + 14, y + 10, 0xFFAAAAAA);
            return;
        }
        int end = Math.min(list.size(), pageOffset + ROWS_PER_PAGE);
        for (int i = pageOffset; i < end; i++) {
            int rowY = y + (i - pageOffset) * 35;
            graphics.fill(panelX + 10, rowY, panelX + panelW - 10, rowY + 29, 0xCC291A1A);
            AdminDashboardPayload.BanRow b = list.get(i);
            graphics.drawString(this.font, "§c" + b.usernames() + " §8[" + b.hwidShort() + "]", panelX + 16, rowY + 5, 0xFFFFFFFF);
            String reason = this.font.plainSubstrByWidth("Причина: " + b.reason(), panelW - 110);
            graphics.drawString(this.font, "§7" + reason, panelX + 16, rowY + 16, 0xFFAAAAAA);
        }
    }

    private void renderProfileLabels(GuiGraphics graphics, int y) {
        graphics.drawString(this.font, "§7Ваш режим невидимости (/vanish):", panelX + 12, y + 2, 0xFFCCCCCC);
        graphics.drawString(this.font, "§7Префикс и цвет ника (без Scoreboard):", panelX + 12, y + 74, 0xFFCCCCCC);
        graphics.drawString(this.font, "§cБан по железу (HWID):", panelX + 12, y + 114, 0xFFFF6666);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private enum BtnStyle {
        NORMAL, ACTIVE, PRIMARY, SUCCESS, DANGER
    }

    private static final class FlatButton extends Button {
        private final BtnStyle style;

        FlatButton(int x, int y, int w, int h, String label, BtnStyle style, OnPress onPress) {
            super(x, y, w, h, Component.literal(label), onPress, DEFAULT_NARRATION);
            this.style = style;
        }

        @Override
        protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean hovered = this.isHoveredOrFocused();
            int bg;
            int border;
            switch (style) {
                case ACTIVE -> {
                    bg = hovered ? 0xFF285580 : 0xFF1E4163;
                    border = 0xFF58A6FF;
                }
                case PRIMARY -> {
                    bg = hovered ? 0xFF2563A8 : 0xFF1B4B80;
                    border = 0xFF4C8ED9;
                }
                case SUCCESS -> {
                    bg = hovered ? 0xFF237A4B : 0xFF1A5E39;
                    border = 0xFF3FB950;
                }
                case DANGER -> {
                    bg = hovered ? 0xFF8C2A32 : 0xFF6B1E25;
                    border = 0xFFF85149;
                }
                default -> {
                    bg = hovered ? 0xFF2C3547 : 0xFF212836;
                    border = hovered ? 0xFF4B5A75 : 0xFF343F54;
                }
            }

            int x1 = this.getX();
            int y1 = this.getY();
            int x2 = x1 + this.getWidth();
            int y2 = y1 + this.getHeight();

            graphics.fill(x1, y1, x2, y2, border);
            graphics.fill(x1 + 1, y1 + 1, x2 - 1, y2 - 1, bg);

            Font font = Minecraft.getInstance().font;
            String text = font.plainSubstrByWidth(this.getMessage().getString(), this.getWidth() - 6);
            int textColor = this.active ? 0xFFFFFFFF : 0xFF888888;
            graphics.drawCenteredString(font, text, x1 + this.getWidth() / 2, y1 + (this.getHeight() - 8) / 2, textColor);
        }
    }
}
