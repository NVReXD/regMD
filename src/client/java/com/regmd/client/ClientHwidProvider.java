package com.regmd.client;

import com.regmd.auth.PasswordHasher;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Generates a deterministic SHA-256 hardware fingerprint (HWID) for the local machine.
 */
public final class ClientHwidProvider {
    private static volatile String cachedHwid;

    private ClientHwidProvider() {
    }

    public static String getHwid() {
        if (cachedHwid != null) {
            return cachedHwid;
        }
        StringBuilder raw = new StringBuilder();
        raw.append(System.getProperty("os.name", "")).append('|');
        raw.append(System.getProperty("os.arch", "")).append('|');
        raw.append(System.getProperty("user.name", "")).append('|');
        raw.append(Runtime.getRuntime().availableProcessors()).append('|');

        try {
            raw.append(InetAddress.getLocalHost().getHostName()).append('|');
        } catch (Exception ignored) {
        }

        List<String> macs = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface nif = interfaces.nextElement();
                if (nif.isLoopback() || nif.isVirtual()) {
                    continue;
                }
                byte[] mac = nif.getHardwareAddress();
                if (mac != null && mac.length > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (byte b : mac) {
                        sb.append(String.format("%02x", b));
                    }
                    macs.add(sb.toString());
                }
            }
        } catch (Exception ignored) {
        }
        Collections.sort(macs);
        raw.append(String.join(",", macs));

        cachedHwid = PasswordHasher.sha256(raw.toString());
        return cachedHwid;
    }
}
