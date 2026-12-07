package com.regmd.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.regmd.RegMdMod;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side configuration for auto-authorization (config/regmd-client.json).
 */
public class ClientAuthConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final ClientAuthConfig INSTANCE = new ClientAuthConfig();

    private final Path configFile;
    private ConfigData data = new ConfigData();

    private ClientAuthConfig() {
        this.configFile = FabricLoader.getInstance().getConfigDir().resolve("regmd-client.json");
        load();
    }

    public static ClientAuthConfig getInstance() {
        return INSTANCE;
    }

    public synchronized void load() {
        if (!Files.exists(configFile)) {
            save();
            return;
        }
        try {
            String json = Files.readString(configFile, StandardCharsets.UTF_8);
            ConfigData loaded = GSON.fromJson(json, ConfigData.class);
            if (loaded != null) {
                if (loaded.savedPasswords == null) {
                    loaded.savedPasswords = new ConcurrentHashMap<>();
                }
                this.data = loaded;
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.error("Failed to load client config from {}", configFile, e);
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(configFile.getParent());
            Files.writeString(configFile, GSON.toJson(data), StandardCharsets.UTF_8);
        } catch (IOException e) {
            RegMdMod.LOGGER.error("Failed to save client config to {}", configFile, e);
        }
    }

    public boolean isAutoAuthEnabled() {
        return data.autoAuthEnabled;
    }

    public void setAutoAuthEnabled(boolean enabled) {
        data.autoAuthEnabled = enabled;
        save();
    }

    public String getPassword(String key) {
        return data.savedPasswords.get(key);
    }

    public void setPassword(String key, String password) {
        data.savedPasswords.put(key, password);
        save();
    }

    public void clearPassword(String key) {
        data.savedPasswords.remove(key);
        save();
    }

    public static String resolveCurrentServerKey(Minecraft client) {
        String playerName = client.getUser().getName();
        ServerData serverData = client.getCurrentServer();
        String host = serverData != null ? serverData.ip : "singleplayer";
        return host.toLowerCase() + "|" + playerName.toLowerCase();
    }

    private static final class ConfigData {
        boolean autoAuthEnabled = true;
        Map<String, String> savedPasswords = new ConcurrentHashMap<>();
    }
}
