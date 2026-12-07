package com.regmd.client;

import com.regmd.network.ModListChunkPayload.ModEntry;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.repository.Pack;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Client-side anti-cheat executor module (obfuscated in release builds):
 * hashes loaded mod JARs (SHA-256) and scans for suspicious cheat classes/packages.
 */
public final class ClientAntiCheat {
    private static final int MAX_FINDINGS = 10000;
    private static final Map<Path, String> HASH_CACHE = new ConcurrentHashMap<>();

    private static final Set<String> SAFE_MOD_IDS = Set.of(
            "minecraft", "java", "fabricloader", "fabric-api", "mixinextras", "regmd"
    );

    private static final List<String> SUSPICIOUS_KEYWORDS = List.of(
            "killaura", "aimbot", "autoclicker", "triggerbot", "wurst",
            "meteorclient", "meteor-client", "meteor_client", "meteordevelopment",
            "liquidbounce", "aristois", "rusherhack", "futureclient", "bleachhack",
            "thunderhack", "nursultan", "expensive", "wexside", "akrien", "deadcode",
            "celestial", "baritone", "cabaletta", "automatone", "xray", "freecam",
            "scaffold", "antikb", "antiknockback", "tracers", "salhack", "earthhack",
            "phobos", "cheatutils", "zergatul", "betterxray", "xtoxray", "madxray",
            "gammautils", "gamma-utils", "fullbright", "sjouwer",
            "simpledupe", "simple_dupe", "simple-dupe", "shulkerdupe",
            "bookdupe", "framedupe", "donkeydupe", "itemdupe", "dupemod", "dupeutils",
            "delux", "deluxe", "energyclient", "epoch", "cortex", "cortexboot",
            "collapseagent", "readysrs", "ez.minar", "lambda",
            "silentrotation", "backtrack", "chams", "airdropsteal", "nameprotect"
    );

    private static final List<String> SUSPICIOUS_PACK_KEYWORDS = List.of(
            "xray", "x-ray", "wallhack", "orefinder", "chestesp", "playeresp", "cavefinder", "fullbright", "gamma"
    );

    private static final List<String> OPAQUE_VANILLA_TEXTURES = List.of(
            "assets/minecraft/textures/block/stone.png",
            "assets/minecraft/textures/block/deepslate.png",
            "assets/minecraft/textures/block/netherrack.png",
            "assets/minecraft/textures/block/dirt.png"
    );

    private static final List<String> CRITICAL_MIXIN_TARGETS = List.of(
            "VisGraph", "class_1747",
            "SectionOcclusionGraph", "class_852",
            "SodiumBlockRenderContext", "LevelSlice",
            "BlockOcclusionCache", "SodiumWorldRenderer", "LightDataAccess",
            "BlockModelRenderer", "class_778",
            "BlockBehaviour$BlockStateBase", "class_4970$class_4971",
            "ServerboundMovePlayerPacket", "class_2828",
            "ServerboundInteractPacket", "class_2824",
            "MultiPlayerGameMode", "class_636",
            "LightTexture", "class_765",
            "OptionInstance", "class_7172",
            "WorldBorder", "class_2784",
            "EntityHitboxDebugRenderer", "class_1065",
            "PlayerPositionLookS2CPacket", "class_2708",
            "ClientboundSetEntityMotionPacket", "class_2743",
            "ProjectileUtil", "class_1675",
            "ChunkLightProvider", "class_3558",
            "EntityRenderDispatcher", "class_898",
            "ItemCooldowns", "class_1796",
            "Connection", "class_2535",
            "shouldRenderFace", "method_9520",
            "isCurrentlyGlowing", "method_5851"
    );

    private ClientAntiCheat() {
    }

    public static List<ModEntry> collectMods() {
        List<ModEntry> result = new ArrayList<>();
        Set<Path> seenJars = new HashSet<>();

        for (ModContainer container : FabricLoader.getInstance().getAllMods()) {
            ModMetadata meta = container.getMetadata();
            String modId = meta.getId();
            if (modId.startsWith("fabric-") || modId.equals("minecraft") || modId.equals("java") || modId.equals("fabricloader")) {
                continue;
            }

            String modName = safe(meta.getName());
            String version = safe(meta.getVersion().getFriendlyString());
            String fileName = "<internal>";
            String sha256 = "";

            try {
                ModOrigin origin = container.getOrigin();
                if (origin.getKind() == ModOrigin.Kind.PATH) {
                    for (Path path : origin.getPaths()) {
                        if (Files.isRegularFile(path)) {
                            seenJars.add(path.toAbsolutePath().normalize());
                            fileName = safe(path.getFileName().toString());
                            sha256 = sha256File(path);
                            break;
                        } else if (Files.isDirectory(path)) {
                            fileName = safe(path.getFileName().toString()) + " (dir)";
                            sha256 = "<directory>";
                        }
                    }
                } else if (origin.getKind() == ModOrigin.Kind.NESTED) {
                    fileName = "nested:" + safe(origin.getParentModId());
                    sha256 = "<nested>";
                }
            } catch (Exception ignored) {
            }

            result.add(new ModEntry(safe(modId), modName, version, fileName, sha256));
        }

        Path modsDir = FabricLoader.getInstance().getGameDir().resolve("mods");
        if (Files.isDirectory(modsDir)) {
            try (Stream<Path> files = Files.list(modsDir)) {
                files.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                        .forEach(p -> {
                            Path norm = p.toAbsolutePath().normalize();
                            if (!seenJars.contains(norm)) {
                                String name = p.getFileName().toString();
                                result.add(new ModEntry("external-jar", name, "unknown", name, sha256File(norm)));
                            }
                        });
            } catch (Exception ignored) {
            }
        }

        collectResourcePacks(result);
        collectShaderPacks(result);

        return result;
    }

    private static void collectResourcePacks(List<ModEntry> result) {
        Set<String> activeFiles = new HashSet<>();
        Path rpDir = FabricLoader.getInstance().getGameDir().resolve("resourcepacks");
        try {
            Minecraft client = Minecraft.getInstance();
            if (client != null && client.getResourcePackRepository() != null) {
                for (Pack pack : client.getResourcePackRepository().getSelectedPacks()) {
                    String id = pack.getId();
                    if (id == null || !id.startsWith("file/")) {
                        continue;
                    }
                    String fileName = id.substring("file/".length());
                    activeFiles.add(fileName);
                    Path packPath = rpDir.resolve(fileName);
                    String hash = Files.isRegularFile(packPath) ? sha256File(packPath) : "<directory>";
                    result.add(new ModEntry("resourcepack", safe(pack.getTitle().getString()), "active", fileName, hash));
                }
            }
        } catch (Exception ignored) {
        }

        if (Files.isDirectory(rpDir)) {
            try (Stream<Path> files = Files.list(rpDir)) {
                files.forEach(p -> {
                    String fileName = p.getFileName().toString();
                    if (activeFiles.contains(fileName)) {
                        return;
                    }
                    String hash = Files.isRegularFile(p) ? sha256File(p) : "<directory>";
                    result.add(new ModEntry("resourcepack", fileName, "installed", fileName, hash));
                });
            } catch (Exception ignored) {
            }
        }
    }

    private static void collectShaderPacks(List<ModEntry> result) {
        String activeShader = readActiveIrisShader();
        Path spDir = FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
        if (!Files.isDirectory(spDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(spDir)) {
            files.forEach(p -> {
                String name = p.getFileName().toString();
                if (name.endsWith(".txt")) {
                    return;
                }
                boolean isActive = activeShader != null && activeShader.equals(name);
                String status = isActive ? "active" : "installed";
                String hash = Files.isRegularFile(p) ? sha256File(p) : "<directory>";
                result.add(new ModEntry("shaderpack", name, status, name, hash));
            });
        } catch (Exception ignored) {
        }
    }

    private static String readActiveIrisShader() {
        Path irisProps = FabricLoader.getInstance().getConfigDir().resolve("iris.properties");
        if (!Files.isRegularFile(irisProps)) {
            return null;
        }
        try {
            for (String line : Files.readAllLines(irisProps)) {
                if (line.startsWith("shaderPack=")) {
                    String val = line.substring("shaderPack=".length()).trim();
                    return val.isEmpty() ? null : val;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static List<String> scanSuspiciousClasses() {
        Set<String> findings = new LinkedHashSet<>();

        // 0. Check JVM arguments for injected Java agents (e.g. CollapseAgent)
        try {
            for (String arg : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (arg.toLowerCase(Locale.ROOT).contains("-javaagent")) {
                    findings.add("javaagent -> " + arg);
                }
            }
        } catch (Exception ignored) {
        }

        // 1. Scan loaded JVM packages
        for (Package pkg : Package.getPackages()) {
            String name = pkg.getName();
            if (isSafePrefix(name)) {
                continue;
            }
            if (matchesSuspicious(name)) {
                findings.add("jvm-pkg -> " + name);
                if (findings.size() >= MAX_FINDINGS) {
                    return new ArrayList<>(findings);
                }
            }
        }

        // 2. Scan mod JAR entries
        Set<Path> jarsToScan = new LinkedHashSet<>();
        for (ModContainer container : FabricLoader.getInstance().getAllMods()) {
            String modId = container.getMetadata().getId();
            if (SAFE_MOD_IDS.contains(modId) || modId.startsWith("fabric-")) {
                continue;
            }
            ModOrigin origin = container.getOrigin();
            if (origin.getKind() == ModOrigin.Kind.PATH) {
                for (Path p : origin.getPaths()) {
                    if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                        jarsToScan.add(p.toAbsolutePath().normalize());
                    }
                }
            }
        }

        Path modsDir = FabricLoader.getInstance().getGameDir().resolve("mods");
        if (Files.isDirectory(modsDir)) {
            try (Stream<Path> files = Files.walk(modsDir, 3)) {
                files.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                        .forEach(p -> jarsToScan.add(p.toAbsolutePath().normalize()));
            } catch (Exception ignored) {
            }
        }

        for (Path jarPath : jarsToScan) {
            String jarName = jarPath.getFileName().toString();
            if (matchesSuspicious(jarName)) {
                findings.add("jar-name -> " + jarName);
            }
            try (ZipFile zip = new ZipFile(jarPath.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    String entryName = entry.getName();
                    if (entryName.equals("fabric.mod.json")) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            String modJson = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                            if (matchesSuspicious(modJson)) {
                                findings.add("mod-json -> " + jarName);
                            }
                        } catch (Exception ignored) {
                        }
                        continue;
                    }
                    if (entryName.startsWith("META-INF/jars/") && entryName.endsWith(".jar")) {
                        scanNestedJar(zip, entry, jarName, findings);
                        if (findings.size() >= MAX_FINDINGS) {
                            return new ArrayList<>(findings);
                        }
                        continue;
                    }
                    if (!entryName.endsWith(".class")) {
                        continue;
                    }
                    String className = entryName.substring(0, entryName.length() - 6).replace('/', '.');
                    if (isSafePrefix(className)) {
                        continue;
                    }
                    if (matchesSuspicious(className)) {
                        findings.add(jarName + " -> " + className);
                        if (findings.size() >= MAX_FINDINGS) {
                            return new ArrayList<>(findings);
                        }
                    } else if (!entry.isDirectory() && entry.getSize() > 0 && entry.getSize() < 131072) {
                        String targetHint = detectSuspiciousMixinBytecode(zip, entry);
                        if (targetHint != null) {
                            findings.add("mixin-cheat -> " + jarName + " (" + className + " -> " + targetHint + ")");
                            if (findings.size() >= MAX_FINDINGS) {
                                return new ArrayList<>(findings);
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }

        // 3. Scan active resource packs and shader packs
        scanSuspiciousPacks(findings);

        return new ArrayList<>(findings);
    }

    private static void scanSuspiciousPacks(Set<String> findings) {
        Set<String> seenRp = new HashSet<>();
        try {
            Minecraft client = Minecraft.getInstance();
            if (client != null && client.getResourcePackRepository() != null) {
                for (Pack pack : client.getResourcePackRepository().getSelectedPacks()) {
                    String id = pack.getId();
                    if (id == null || !id.startsWith("file/")) {
                        continue;
                    }
                    String fileName = id.substring("file/".length());
                    seenRp.add(fileName);
                    if (matchesSuspiciousPack(fileName) || matchesSuspiciousPack(pack.getTitle().getString())) {
                        findings.add("resourcepack(active) -> " + fileName);
                        if (findings.size() >= MAX_FINDINGS) {
                            return;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        Path rpDir = FabricLoader.getInstance().getGameDir().resolve("resourcepacks");
        if (Files.isDirectory(rpDir)) {
            try (Stream<Path> files = Files.list(rpDir)) {
                for (Path p : files.toList()) {
                    String fileName = p.getFileName().toString();
                    if (!seenRp.contains(fileName) && matchesSuspiciousPack(fileName)) {
                        findings.add("resourcepack(installed) -> " + fileName);
                        if (findings.size() >= MAX_FINDINGS) {
                            return;
                        }
                    }
                    scanPackTextureAlpha(p, fileName, findings);
                    if (findings.size() >= MAX_FINDINGS) {
                        return;
                    }
                }
            } catch (Exception ignored) {
            }
        }

        String activeShader = readActiveIrisShader();
        if (activeShader != null && matchesSuspiciousPack(activeShader)) {
            findings.add("shaderpack(active) -> " + activeShader);
            if (findings.size() >= MAX_FINDINGS) {
                return;
            }
        }

        Path spDir = FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
        if (Files.isDirectory(spDir)) {
            try (Stream<Path> files = Files.list(spDir)) {
                for (Path p : files.toList()) {
                    String fileName = p.getFileName().toString();
                    if (fileName.endsWith(".txt") || (activeShader != null && activeShader.equals(fileName))) {
                        continue;
                    }
                    if (matchesSuspiciousPack(fileName)) {
                        findings.add("shaderpack(installed) -> " + fileName);
                        if (findings.size() >= MAX_FINDINGS) {
                            return;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private static boolean matchesSuspiciousPack(String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        for (String keyword : SUSPICIOUS_PACK_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSafePrefix(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.startsWith("net.minecraft.")
                || lower.startsWith("net.fabricmc.")
                || lower.startsWith("com.mojang.")
                || lower.startsWith("org.spongepowered.")
                || lower.startsWith("net.irisshaders.")
                || lower.startsWith("net.caffeinemc.")
                || lower.startsWith("me.jellysquid.")
                || lower.startsWith("com.terraformersmc.")
                || lower.startsWith("dev.emi.")
                || lower.startsWith("me.shedaniel.")
                || lower.startsWith("dev.tr7zw.")
                || lower.startsWith("com.logisticscraft.")
                || lower.startsWith("net.raphimc.")
                || lower.startsWith("com.ferritecore.")
                || lower.startsWith("me.flashyreese.")
                || lower.startsWith("com.kbrz.")
                || lower.startsWith("com.regmd.")
                || lower.startsWith("regmd.o.")
                || lower.startsWith("java.")
                || lower.startsWith("javax.")
                || lower.startsWith("sun.")
                || lower.startsWith("jdk.");
    }

    private static void scanNestedJar(ZipFile parentZip, ZipEntry nestedEntry, String parentJarName, Set<String> findings) {
        String nestedName = nestedEntry.getName();
        if (matchesSuspicious(nestedName)) {
            findings.add("nested-jar -> " + parentJarName + " (" + nestedName + ")");
            if (findings.size() >= MAX_FINDINGS) {
                return;
            }
        }
        try (ZipInputStream zis = new ZipInputStream(parentZip.getInputStream(nestedEntry))) {
            ZipEntry inner;
            while ((inner = zis.getNextEntry()) != null) {
                String innerName = inner.getName();
                if (innerName.endsWith(".class")) {
                    String className = innerName.substring(0, innerName.length() - 6).replace('/', '.');
                    if (!isSafePrefix(className) && matchesSuspicious(className)) {
                        findings.add(parentJarName + "!" + nestedName + " -> " + className);
                        if (findings.size() >= MAX_FINDINGS) {
                            return;
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String detectSuspiciousMixinBytecode(ZipFile zip, ZipEntry entry) {
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] bytes = in.readAllBytes();
            String content = new String(bytes, StandardCharsets.ISO_8859_1);
            if (!content.contains("org/spongepowered/asm/mixin/Mixin")) {
                return null;
            }
            for (String target : CRITICAL_MIXIN_TARGETS) {
                if (content.contains(target)) {
                    return target;
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void scanPackTextureAlpha(Path packPath, String packName, Set<String> findings) {
        if (Files.isRegularFile(packPath) && packName.toLowerCase(Locale.ROOT).endsWith(".zip")) {
            try (ZipFile zip = new ZipFile(packPath.toFile())) {
                for (String texPath : OPAQUE_VANILLA_TEXTURES) {
                    ZipEntry entry = zip.getEntry(texPath);
                    if (entry == null) {
                        continue;
                    }
                    try (InputStream in = zip.getInputStream(entry)) {
                        int transparentPct = computeTransparentPercent(in);
                        if (transparentPct > 5) {
                            findings.add("xray-texture -> " + packName + " (" + texPath.substring(texPath.lastIndexOf('/') + 1) + ": " + transparentPct + "% transparent)");
                            return;
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        } else if (Files.isDirectory(packPath)) {
            for (String texPath : OPAQUE_VANILLA_TEXTURES) {
                Path file = packPath.resolve(texPath);
                if (!Files.isRegularFile(file)) {
                    continue;
                }
                try (InputStream in = Files.newInputStream(file)) {
                    int transparentPct = computeTransparentPercent(in);
                    if (transparentPct > 5) {
                        findings.add("xray-texture -> " + packName + " (" + file.getFileName() + ": " + transparentPct + "% transparent)");
                        return;
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static int computeTransparentPercent(InputStream in) {
        try {
            BufferedImage img = ImageIO.read(in);
            if (img == null) {
                return 0;
            }
            int w = img.getWidth();
            int h = img.getHeight();
            int total = w * h;
            if (total == 0) {
                return 0;
            }
            int transparent = 0;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int alpha = (img.getRGB(x, y) >>> 24) & 0xFF;
                    if (alpha < 250) {
                        transparent++;
                    }
                }
            }
            return (transparent * 100) / total;
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean matchesSuspicious(String target) {
        String lower = target.toLowerCase(Locale.ROOT);
        for (String keyword : SUSPICIOUS_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static String safe(String s) {
        return s == null ? "" : s;
    }

    private static String sha256File(Path path) {
        return HASH_CACHE.computeIfAbsent(path, p -> {
            try (InputStream in = Files.newInputStream(p)) {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
                byte[] hash = digest.digest();
                StringBuilder hex = new StringBuilder(hash.length * 2);
                for (byte b : hash) {
                    hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                    hex.append(Character.forDigit(b & 0xF, 16));
                }
                return hex.toString();
            } catch (Exception e) {
                return "<error>";
            }
        });
    }
}
