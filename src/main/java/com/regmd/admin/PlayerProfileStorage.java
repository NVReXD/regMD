package com.regmd.admin;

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
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persists per-player prefixes, nick colors, and vanish state in config/regmd/profiles.json.
 */
public class PlayerProfileStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, PlayerProfile>>() {}.getType();

    private final Path profilesFile;
    private final Map<String, PlayerProfile> profiles = new ConcurrentHashMap<>();

    public PlayerProfileStorage() {
        this.profilesFile = FabricLoader.getInstance().getConfigDir().resolve("regmd").resolve("profiles.json");
        load();
    }

    public synchronized void load() {
        profiles.clear();
        if (!Files.exists(profilesFile)) {
            return;
        }
        try {
            String json = Files.readString(profilesFile, StandardCharsets.UTF_8);
            Map<String, PlayerProfile> loaded = GSON.fromJson(json, MAP_TYPE);
            if (loaded != null) {
                profiles.putAll(loaded);
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.error("Failed to load player profiles from {}", profilesFile, e);
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(profilesFile.getParent());
            Files.writeString(profilesFile, GSON.toJson(profiles, MAP_TYPE), StandardCharsets.UTF_8);
        } catch (IOException e) {
            RegMdMod.LOGGER.error("Failed to save player profiles to {}", profilesFile, e);
        }
    }

    public PlayerProfile getOrDefault(UUID uuid) {
        return profiles.getOrDefault(uuid.toString(), new PlayerProfile("", "", false, true));
    }

    public void setPrefix(UUID uuid, String prefix) {
        PlayerProfile current = getOrDefault(uuid);
        profiles.put(uuid.toString(), new PlayerProfile(prefix == null ? "" : prefix, current.nickColor(), current.vanished(), current.hideInTab()));
        save();
    }

    public void setNickColor(UUID uuid, String color) {
        PlayerProfile current = getOrDefault(uuid);
        profiles.put(uuid.toString(), new PlayerProfile(current.prefix(), color == null ? "" : color, current.vanished(), current.hideInTab()));
        save();
    }

    public void setVanished(UUID uuid, boolean vanished, boolean hideInTab) {
        PlayerProfile current = getOrDefault(uuid);
        profiles.put(uuid.toString(), new PlayerProfile(current.prefix(), current.nickColor(), vanished, hideInTab));
        save();
    }

    public Map<String, PlayerProfile> getAll() {
        return profiles;
    }

    public record PlayerProfile(String prefix, String nickColor, boolean vanished, boolean hideInTab) {
    }
}
