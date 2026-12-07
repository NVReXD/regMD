package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * S2C payload sending a player's mods/resourcepacks/shaders and suspicious findings
 * directly into the OP-4 /adm GUI inspector.
 */
public record AdminModInspectPayload(
        String playerName,
        List<ModListChunkPayload.ModEntry> entries,
        List<String> findings
) implements CustomPacketPayload {

    public static final Type<AdminModInspectPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "admin_mod_inspect"));

    public static final StreamCodec<FriendlyByteBuf, AdminModInspectPayload> STREAM_CODEC =
            StreamCodec.of(AdminModInspectPayload::write, AdminModInspectPayload::read);

    private static void write(FriendlyByteBuf buf, AdminModInspectPayload p) {
        buf.writeUtf(p.playerName, 64);
        buf.writeVarInt(p.entries.size());
        for (ModListChunkPayload.ModEntry e : p.entries) {
            buf.writeUtf(e.modId(), 128);
            buf.writeUtf(e.modName(), 256);
            buf.writeUtf(e.version(), 128);
            buf.writeUtf(e.fileName(), 256);
            buf.writeUtf(e.sha256(), 128);
        }
        buf.writeVarInt(p.findings.size());
        for (String f : p.findings) {
            buf.writeUtf(f, 256);
        }
    }

    private static AdminModInspectPayload read(FriendlyByteBuf buf) {
        String playerName = buf.readUtf(64);
        int eCount = buf.readVarInt();
        List<ModListChunkPayload.ModEntry> entries = new ArrayList<>(eCount);
        for (int i = 0; i < eCount; i++) {
            entries.add(new ModListChunkPayload.ModEntry(
                    buf.readUtf(128),
                    buf.readUtf(256),
                    buf.readUtf(128),
                    buf.readUtf(256),
                    buf.readUtf(128)
            ));
        }
        int fCount = buf.readVarInt();
        List<String> findings = new ArrayList<>(fCount);
        for (int i = 0; i < fCount; i++) {
            findings.add(buf.readUtf(256));
        }
        return new AdminModInspectPayload(playerName, entries, findings);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
