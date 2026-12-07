package com.regmd.auth;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.regmd.RegMdMod;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Persists smurf/alt-account HWID alerts in config/regmd/smurf_alerts.json
 * so offline OP players are notified upon their next login.
 */
public class SmurfAlertStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type LIST_TYPE = new TypeToken<List<SmurfAlert>>() {}.getType();
    private static final int MAX_ALERTS = 100;

    private final Path alertsFile;
    private final List<SmurfAlert> alerts = new ArrayList<>();

    public SmurfAlertStorage() {
        this.alertsFile = FabricLoader.getInstance().getConfigDir().resolve("regmd").resolve("smurf_alerts.json");
        load();
    }

    public synchronized void load() {
        alerts.clear();
        if (!Files.exists(alertsFile)) {
            return;
        }
        try {
            String json = Files.readString(alertsFile, StandardCharsets.UTF_8);
            List<SmurfAlert> loaded = GSON.fromJson(json, LIST_TYPE);
            if (loaded != null) {
                alerts.addAll(loaded);
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.error("Failed to load smurf alerts from {}", alertsFile, e);
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(alertsFile.getParent());
            Files.writeString(alertsFile, GSON.toJson(alerts, LIST_TYPE), StandardCharsets.UTF_8);
        } catch (IOException e) {
            RegMdMod.LOGGER.error("Failed to save smurf alerts to {}", alertsFile, e);
        }
    }

    public synchronized void recordAlert(
            String mainUsername,
            String mainUuid,
            String altUsername,
            String altUuid,
            String hwid,
            Set<String> alreadyNotifiedOpUuids
    ) {
        SmurfAlert alert = new SmurfAlert(
                mainUsername,
                mainUuid,
                altUsername,
                altUuid,
                hwid,
                System.currentTimeMillis(),
                new HashSet<>(alreadyNotifiedOpUuids)
        );
        alerts.add(alert);
        while (alerts.size() > MAX_ALERTS) {
            alerts.remove(0);
        }
        save();
    }

    public synchronized List<SmurfAlert> consumeUnreadForOp(UUID opUuid) {
        String opId = opUuid.toString();
        List<SmurfAlert> unread = new ArrayList<>();
        boolean changed = false;
        for (SmurfAlert alert : alerts) {
            if (alert.notifiedOpUuids == null) {
                alert.notifiedOpUuids = new HashSet<>();
            }
            if (!alert.notifiedOpUuids.contains(opId)) {
                unread.add(alert);
                alert.notifiedOpUuids.add(opId);
                changed = true;
            }
        }
        if (changed) {
            save();
        }
        return unread;
    }

    public static final class SmurfAlert {
        public String mainUsername;
        public String mainUuid;
        public String altUsername;
        public String altUuid;
        public String hwid;
        public long timestamp;
        public Set<String> notifiedOpUuids;

        public SmurfAlert(
                String mainUsername,
                String mainUuid,
                String altUsername,
                String altUuid,
                String hwid,
                long timestamp,
                Set<String> notifiedOpUuids
        ) {
            this.mainUsername = mainUsername;
            this.mainUuid = mainUuid;
            this.altUsername = altUsername;
            this.altUuid = altUuid;
            this.hwid = hwid;
            this.timestamp = timestamp;
            this.notifiedOpUuids = notifiedOpUuids;
        }
    }
}
