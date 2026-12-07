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
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persists hardware (HWID) bans in config/regmd/hwid_bans.json.
 */
public class HwidBanStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, HwidBanRecord>>() {}.getType();

    private final Path bansFile;
    private final Map<String, HwidBanRecord> bans = new ConcurrentHashMap<>();

    public HwidBanStorage() {
        this.bansFile = FabricLoader.getInstance().getConfigDir().resolve("regmd").resolve("hwid_bans.json");
        load();
    }

    public synchronized void load() {
        bans.clear();
        if (!Files.exists(bansFile)) {
            return;
        }
        try {
            String json = Files.readString(bansFile, StandardCharsets.UTF_8);
            Map<String, HwidBanRecord> loaded = GSON.fromJson(json, MAP_TYPE);
            if (loaded != null) {
                bans.putAll(loaded);
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.error("Failed to load HWID bans from {}", bansFile, e);
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(bansFile.getParent());
            Files.writeString(bansFile, GSON.toJson(bans, MAP_TYPE), StandardCharsets.UTF_8);
        } catch (IOException e) {
            RegMdMod.LOGGER.error("Failed to save HWID bans to {}", bansFile, e);
        }
    }

    public boolean isBanned(String hwid) {
        return getBan(hwid) != null;
    }

    public HwidBanRecord getBan(String hwid) {
        if (hwid == null || hwid.isBlank()) {
            return null;
        }
        return bans.get(hwid.toLowerCase());
    }

    public void ban(String hwid, String primaryUsername, List<String> allUsernames, String uuid, String reason, String bannedBy) {
        String key = hwid.toLowerCase();
        List<String> caught = new ArrayList<>();
        if (primaryUsername != null && !primaryUsername.isBlank()) {
            caught.add(primaryUsername);
        }
        if (allUsernames != null) {
            for (String u : allUsernames) {
                if (u != null && !u.isBlank() && caught.stream().noneMatch(existing -> existing.equalsIgnoreCase(u))) {
                    caught.add(u);
                }
            }
        }
        bans.put(key, new HwidBanRecord(
                key,
                primaryUsername,
                caught,
                uuid,
                reason,
                bannedBy,
                System.currentTimeMillis()
        ));
        save();
    }

    public void recordCaughtUsername(String hwid, String username) {
        if (hwid == null || hwid.isBlank() || username == null || username.isBlank()) {
            return;
        }
        HwidBanRecord existing = bans.get(hwid.toLowerCase());
        if (existing == null) {
            return;
        }
        List<String> list = existing.caughtUsernames() != null ? new ArrayList<>(existing.caughtUsernames()) : new ArrayList<>();
        boolean already = list.stream().anyMatch(u -> u.equalsIgnoreCase(username));
        if (!already) {
            list.add(username);
            bans.put(existing.hwid(), new HwidBanRecord(
                    existing.hwid(),
                    existing.primaryUsername(),
                    list,
                    existing.lastKnownUuid(),
                    existing.reason(),
                    existing.bannedBy(),
                    existing.bannedAt()
            ));
            save();
        }
    }

    public HwidBanRecord unban(String hwidOrUsername) {
        if (hwidOrUsername == null || hwidOrUsername.isBlank()) {
            return null;
        }
        String key = hwidOrUsername.toLowerCase();
        HwidBanRecord removed = bans.remove(key);
        if (removed != null) {
            save();
            return removed;
        }
        for (Map.Entry<String, HwidBanRecord> entry : bans.entrySet()) {
            HwidBanRecord rec = entry.getValue();
            boolean matchesPrimary = rec.primaryUsername() != null && rec.primaryUsername().equalsIgnoreCase(hwidOrUsername);
            boolean matchesCaught = rec.caughtUsernames() != null
                    && rec.caughtUsernames().stream().anyMatch(u -> u.equalsIgnoreCase(hwidOrUsername));
            if (matchesPrimary || matchesCaught) {
                removed = bans.remove(entry.getKey());
                save();
                return removed;
            }
        }
        return null;
    }

    public Collection<HwidBanRecord> listBans() {
        return bans.values();
    }

    public record HwidBanRecord(
            String hwid,
            String primaryUsername,
            List<String> caughtUsernames,
            String lastKnownUuid,
            String reason,
            String bannedBy,
            long bannedAt
    ) {
    }
}
