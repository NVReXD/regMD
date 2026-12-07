package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S chunked packet containing AES-256-GCM encrypted client mod metadata (name, file name, SHA-256 hash).
 */
public record ModListChunkPayload(
        String requestId,
        int chunkIndex,
        int totalChunks,
        byte[] encryptedEntries
) implements CustomPacketPayload {

    public static final Type<ModListChunkPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "mod_list_chunk"));

    public static final StreamCodec<FriendlyByteBuf, ModListChunkPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeUtf(payload.requestId, 64);
                        buf.writeVarInt(payload.chunkIndex);
                        buf.writeVarInt(payload.totalChunks);
                        buf.writeByteArray(payload.encryptedEntries);
                    },
                    buf -> new ModListChunkPayload(
                            buf.readUtf(64),
                            buf.readVarInt(),
                            buf.readVarInt(),
                            buf.readByteArray(28000)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record ModEntry(String modId, String modName, String version, String fileName, String sha256) {
    }
}
