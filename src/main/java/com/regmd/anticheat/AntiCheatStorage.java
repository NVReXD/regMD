package com.regmd.anticheat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.regmd.RegMdMod;
import com.regmd.network.ModListChunkPayload.ModEntry;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Persists mod hash dumps (config/regmd/anticheat/mod_dumps/) and suspicious class alerts
 * (config/regmd/anticheat/suspicious_alerts.json & suspicious/<player>.log).
 */
public class AntiCheatStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type ALERT_LIST_TYPE = new TypeToken<List<SuspiciousAlert>>() {}.getType();
    private static final int MAX_ALERTS = 100;
    private static final DateTimeFormatter FILE_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter LOG_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final Path baseDir;
    private final Path modDumpsDir;
    private final Path suspiciousDir;
    private final Path alertsFile;
    private final List<SuspiciousAlert> alerts = new ArrayList<>();

    public AntiCheatStorage() {
        this.baseDir = FabricLoader.getInstance().getConfigDir().resolve("regmd").resolve("anticheat");
        this.modDumpsDir = baseDir.resolve("mod_dumps");
        this.suspiciousDir = baseDir.resolve("suspicious");
        this.alertsFile = baseDir.resolve("suspicious_alerts.json");
        loadAlerts();
    }

    public Path saveModDump(String playerName, UUID uuid, List<ModEntry> allEntries) throws IOException {
        String safeName = sanitizeName(playerName);
        Path playerDir = modDumpsDir.resolve(safeName);
        Files.createDirectories(playerDir);
        String stamp = FILE_TIME_FMT.format(Instant.now());
        Path outFile = playerDir.resolve(stamp + ".json");

        List<ModEntry> mods = new ArrayList<>();
        List<ModEntry> resourcepacks = new ArrayList<>();
        List<ModEntry> shaderpacks = new ArrayList<>();
        for (ModEntry entry : allEntries) {
            if ("resourcepack".equals(entry.modId())) {
                resourcepacks.add(entry);
            } else if ("shaderpack".equals(entry.modId())) {
                shaderpacks.add(entry);
            } else {
                mods.add(entry);
            }
        }

        ModDump dump = new ModDump(
                playerName,
                uuid.toString(),
                System.currentTimeMillis(),
                mods.size(),
                resourcepacks.size(),
                shaderpacks.size(),
                mods,
                resourcepacks,
                shaderpacks
        );
        Files.writeString(outFile, GSON.toJson(dump), StandardCharsets.UTF_8);
        return outFile;
    }

    public synchronized void loadAlerts() {
        alerts.clear();
        if (!Files.exists(alertsFile)) {
            return;
        }
        try {
            String json = Files.readString(alertsFile, StandardCharsets.UTF_8);
            List<SuspiciousAlert> loaded = GSON.fromJson(json, ALERT_LIST_TYPE);
            if (loaded != null) {
                alerts.addAll(loaded);
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.error("Failed to load suspicious alerts from {}", alertsFile, e);
        }
    }

    public synchronized void saveAlerts() {
        try {
            Files.createDirectories(alertsFile.getParent());
            Files.writeString(alertsFile, GSON.toJson(alerts, ALERT_LIST_TYPE), StandardCharsets.UTF_8);
        } catch (IOException e) {
            RegMdMod.LOGGER.error("Failed to save suspicious alerts to {}", alertsFile, e);
        }
    }

    public synchronized void recordSuspiciousAlert(
            String playerName,
            UUID uuid,
            List<String> findings,
            Set<String> alreadyNotifiedOpUuids
    ) {
        long now = System.currentTimeMillis();
        SuspiciousAlert alert = new SuspiciousAlert(
                playerName,
                uuid.toString(),
                new ArrayList<>(findings),
                now,
                new HashSet<>(alreadyNotifiedOpUuids)
        );
        alerts.add(alert);
        while (alerts.size() > MAX_ALERTS) {
            alerts.remove(0);
        }
        saveAlerts();
        appendSuspiciousLog(playerName, uuid, findings, now);
    }

    private void appendSuspiciousLog(String playerName, UUID uuid, List<String> findings, long timestamp) {
        try {
            String safeName = playerName.replaceAll("[^a-zA-Z0-9_.-]", "_");
            Path playerDir = suspiciousDir.resolve(safeName);
            Files.createDirectories(playerDir);

            String firstRaw = findings.isEmpty() ? "unknown" : findings.get(0);
            int arrowIdx = firstRaw.indexOf("->");
            String firstClass = arrowIdx != -1 ? firstRaw.substring(arrowIdx + 2).trim() : firstRaw;
            String safeFirstClass = firstClass.replaceAll("[^a-zA-Z0-9_.-]", "_");
            if (safeFirstClass.length() > 60) {
                safeFirstClass = safeFirstClass.substring(0, 60);
            }

            String stamp = FILE_TIME_FMT.format(Instant.ofEpochMilli(timestamp));
            Path logFile = playerDir.resolve(stamp + "_" + safeFirstClass + ".log");

            StringBuilder sb = new StringBuilder();
            sb.append("[").append(LOG_TIME_FMT.format(Instant.ofEpochMilli(timestamp))).append("] ");
            sb.append(playerName).append(" (").append(uuid).append(") - ");
            sb.append(findings.size()).append(" suspicious findings:\n");
            for (String f : findings) {
                sb.append("  - ").append(f).append('\n');
            }
            Files.writeString(
                    logFile,
                    sb.toString(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.APPEND
            );
        } catch (IOException e) {
            RegMdMod.LOGGER.error("Failed to write suspicious log for {}", playerName, e);
        }
    }

    public synchronized List<SuspiciousAlert> consumeUnreadForOp(UUID opUuid) {
        String opId = opUuid.toString();
        List<SuspiciousAlert> unread = new ArrayList<>();
        boolean changed = false;
        for (SuspiciousAlert alert : alerts) {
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
            saveAlerts();
        }
        return unread;
    }

    public synchronized List<SuspiciousAlert> getRecentAlerts() {
        return new ArrayList<>(alerts);
    }

    public synchronized List<String> getFindingsForPlayer(String playerName) {
        java.util.LinkedHashSet<String> result = new java.util.LinkedHashSet<>();
        for (SuspiciousAlert a : alerts) {
            if (a.playerName != null && a.playerName.equalsIgnoreCase(playerName) && a.findings != null) {
                result.addAll(a.findings);
            }
        }
        return new ArrayList<>(result);
    }

    public synchronized ClearResult clearPlayerData(String playerName) {
        String safeName = sanitizeName(playerName);
        int deletedFiles = 0;

        deletedFiles += deleteDirectoryRecursively(suspiciousDir.resolve(safeName));
        deletedFiles += deleteDirectoryRecursively(modDumpsDir.resolve(safeName));

        // Also clean up any legacy flat files if present
        try {
            if (Files.deleteIfExists(suspiciousDir.resolve(safeName + ".log"))) {
                deletedFiles++;
            }
            if (Files.isDirectory(modDumpsDir)) {
                try (var stream = Files.list(modDumpsDir)) {
                    for (Path p : stream.toList()) {
                        if (Files.isRegularFile(p) && p.getFileName().toString().startsWith(safeName + "_")) {
                            if (Files.deleteIfExists(p)) {
                                deletedFiles++;
                            }
                        }
                    }
                }
            }
        } catch (IOException ignored) {
        }

        int beforeAlerts = alerts.size();
        alerts.removeIf(a -> a.playerName != null && a.playerName.equalsIgnoreCase(playerName));
        int removedAlerts = beforeAlerts - alerts.size();
        if (removedAlerts > 0) {
            saveAlerts();
        }

        return new ClearResult(deletedFiles, removedAlerts);
    }

    private static String sanitizeName(String playerName) {
        return playerName.replaceAll("[^a-zA-Z0-9_.-]", "_");
    }

    private static int deleteDirectoryRecursively(Path dir) {
        if (!Files.exists(dir)) {
            return 0;
        }
        int count = 0;
        try (var walk = Files.walk(dir)) {
            List<Path> paths = walk.sorted((a, b) -> b.compareTo(a)).toList();
            for (Path p : paths) {
                boolean isFile = Files.isRegularFile(p);
                if (Files.deleteIfExists(p) && isFile) {
                    count++;
                }
            }
        } catch (IOException ignored) {
        }
        return count;
    }

    public record ClearResult(int deletedFiles, int removedAlerts) {
    }

    public static final class ModDump {
        public String playerName;
        public String uuid;
        public long timestamp;
        public int modCount;
        public int resourcePackCount;
        public int shaderPackCount;
        public List<ModEntry> mods;
        public List<ModEntry> resourcepacks;
        public List<ModEntry> shaderpacks;

        public ModDump(
                String playerName,
                String uuid,
                long timestamp,
                int modCount,
                int resourcePackCount,
                int shaderPackCount,
                List<ModEntry> mods,
                List<ModEntry> resourcepacks,
                List<ModEntry> shaderpacks
        ) {
            this.playerName = playerName;
            this.uuid = uuid;
            this.timestamp = timestamp;
            this.modCount = modCount;
            this.resourcePackCount = resourcePackCount;
            this.shaderPackCount = shaderPackCount;
            this.mods = mods;
            this.resourcepacks = resourcepacks;
            this.shaderpacks = shaderpacks;
        }
    }

    public static final class SuspiciousAlert {
        public String playerName;
        public String uuid;
        public List<String> findings;
        public long timestamp;
        public Set<String> notifiedOpUuids;

        public SuspiciousAlert(
                String playerName,
                String uuid,
                List<String> findings,
                long timestamp,
                Set<String> notifiedOpUuids
        ) {
            this.playerName = playerName;
            this.uuid = uuid;
            this.findings = findings;
            this.timestamp = timestamp;
            this.notifiedOpUuids = notifiedOpUuids;
        }
    }
}
