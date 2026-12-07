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
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Persists registered player accounts (UUID, username, SHA-256 password hash) to config/regmd/accounts.json.
 */
public class AuthStorage {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type MAP_TYPE = new TypeToken<Map<String, AccountRecord>>() {}.getType();

    private final Path storageFile;
    private final Map<String, AccountRecord> accounts = new ConcurrentHashMap<>();

    public AuthStorage() {
        this.storageFile = FabricLoader.getInstance().getConfigDir().resolve("regmd").resolve("accounts.json");
        load();
    }

    public synchronized void load() {
        accounts.clear();
        if (!Files.exists(storageFile)) {
            return;
        }
        try {
            String json = Files.readString(storageFile, StandardCharsets.UTF_8);
            Map<String, AccountRecord> loaded = GSON.fromJson(json, MAP_TYPE);
            if (loaded != null) {
                accounts.putAll(loaded);
            }
        } catch (Exception e) {
            RegMdMod.LOGGER.error("Failed to load accounts from {}", storageFile, e);
        }
    }

    public synchronized void save() {
        try {
            Files.createDirectories(storageFile.getParent());
            Files.writeString(storageFile, GSON.toJson(accounts, MAP_TYPE), StandardCharsets.UTF_8);
        } catch (IOException e) {
            RegMdMod.LOGGER.error("Failed to save accounts to {}", storageFile, e);
        }
    }

    public boolean isRegistered(UUID uuid) {
        return accounts.containsKey(uuid.toString());
    }

    public AccountRecord getAccount(UUID uuid) {
        return accounts.get(uuid.toString());
    }

    public AccountRecord findByUsername(String username) {
        if (username == null || username.isBlank()) {
            return null;
        }
        for (AccountRecord record : accounts.values()) {
            if (record.username().equalsIgnoreCase(username)) {
                return record;
            }
        }
        return null;
    }

    public List<AccountRecord> findAccountsByHwid(String hwid, UUID excludeUuid) {
        List<AccountRecord> matches = new ArrayList<>();
        if (hwid == null || hwid.isBlank()) {
            return matches;
        }
        String excluded = excludeUuid != null ? excludeUuid.toString() : "";
        for (AccountRecord record : accounts.values()) {
            if (record.uuid().equals(excluded)) {
                continue;
            }
            if (record.hwid() != null && !record.hwid().isEmpty()
                    && PasswordHasher.constantTimeEquals(hwid, record.hwid())) {
                matches.add(record);
            }
        }
        return matches;
    }

    public void register(UUID uuid, String username, String passwordHash, String hwid) {
        AccountRecord record = new AccountRecord(
                uuid.toString(),
                username,
                passwordHash,
                hwid,
                System.currentTimeMillis()
        );
        accounts.put(uuid.toString(), record);
        save();
    }

    public void updateHwid(UUID uuid, String hwid) {
        AccountRecord existing = accounts.get(uuid.toString());
        if (existing == null) {
            return;
        }
        accounts.put(uuid.toString(), new AccountRecord(
                existing.uuid(),
                existing.username(),
                existing.sha256(),
                hwid,
                existing.registeredAt()
        ));
        save();
    }

    public record AccountRecord(String uuid, String username, String sha256, String hwid, long registeredAt) {
    }
}
