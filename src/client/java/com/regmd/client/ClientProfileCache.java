package com.regmd.client;

import com.regmd.admin.TextFormatUtil;
import com.regmd.network.ProfileSyncPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side cache for synced player profiles (with pre-formatted Components) and server TPS/MSPT.
 */
public final class ClientProfileCache {
    private static final Map<UUID, CachedProfile> PROFILES = new ConcurrentHashMap<>();
    private static volatile double serverTps = 20.0;
    private static volatile double serverMspt = 0.0;
    private static volatile boolean statsReceived = false;

    private static volatile double lastFooterTps = -1.0;
    private static volatile double lastFooterMspt = -1.0;
    private static volatile int lastFooterPing = -1;
    private static volatile Component cachedFooter = null;

    private ClientProfileCache() {
    }

    public static void updateProfiles(ProfileSyncPayload payload) {
        PROFILES.clear();
        for (ProfileSyncPayload.Entry entry : payload.entries()) {
            PROFILES.put(entry.uuid(), new CachedProfile(entry));
        }
    }

    public static CachedProfile getCached(UUID uuid) {
        return PROFILES.get(uuid);
    }

    public static ProfileSyncPayload.Entry getProfile(UUID uuid) {
        CachedProfile cached = PROFILES.get(uuid);
        return cached != null ? cached.entry : null;
    }

    public static void updateStats(double tps, double mspt) {
        serverTps = tps;
        serverMspt = mspt;
        statsReceived = true;
    }

    public static boolean hasStats() {
        return statsReceived;
    }

    public static Component getOrBuildFooter(int selfPing) {
        double tps = serverTps;
        double mspt = serverMspt;
        if (cachedFooter != null
                && Double.compare(tps, lastFooterTps) == 0
                && Double.compare(mspt, lastFooterMspt) == 0
                && selfPing == lastFooterPing) {
            return cachedFooter;
        }
        ChatFormatting tpsColor = tps >= 18.0 ? ChatFormatting.GREEN : (tps >= 14.0 ? ChatFormatting.YELLOW : ChatFormatting.RED);
        ChatFormatting pingColor = selfPing < 60 ? ChatFormatting.GREEN : (selfPing < 150 ? ChatFormatting.YELLOW : ChatFormatting.RED);

        Component footer = Component.literal("TPS: ").withStyle(ChatFormatting.GRAY)
                .append(Component.literal(String.format(Locale.US, "%.1f", tps)).withStyle(tpsColor))
                .append(Component.literal(" | MSPT: ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(String.format(Locale.US, "%.1fms", mspt)).withStyle(ChatFormatting.AQUA))
                .append(Component.literal(" | Ping: ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal(selfPing + "ms").withStyle(pingColor));

        lastFooterTps = tps;
        lastFooterMspt = mspt;
        lastFooterPing = selfPing;
        cachedFooter = footer;
        return footer;
    }

    public static void clear() {
        PROFILES.clear();
        serverTps = 20.0;
        serverMspt = 0.0;
        statsReceived = false;
        lastFooterTps = -1.0;
        lastFooterMspt = -1.0;
        lastFooterPing = -1;
        cachedFooter = null;
    }

    public static final class CachedProfile {
        public final ProfileSyncPayload.Entry entry;
        public final boolean hasCustomDisplay;
        private Component cachedDisplayName;
        private String cachedForPlayerName;

        CachedProfile(ProfileSyncPayload.Entry entry) {
            this.entry = entry;
            boolean hasPrefix = entry.prefix() != null && !entry.prefix().isEmpty();
            boolean hasColor = entry.nickColor() != null && !entry.nickColor().isEmpty();
            this.hasCustomDisplay = hasPrefix || hasColor || entry.vanished();
        }

        public Component getFormattedName(String playerName) {
            if (cachedDisplayName == null || !playerName.equals(cachedForPlayerName)) {
                cachedForPlayerName = playerName;
                cachedDisplayName = TextFormatUtil.formatDisplayName(
                        playerName,
                        entry.prefix(),
                        entry.nickColor(),
                        entry.vanished()
                );
            }
            return cachedDisplayName;
        }
    }
}
