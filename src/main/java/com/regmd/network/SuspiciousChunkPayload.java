package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S chunked packet containing AES-256-GCM encrypted suspicious class/pack findings.
 */
public record SuspiciousChunkPayload(
        String batchId,
        int chunkIndex,
        int totalChunks,
        byte[] encryptedFindings
) implements CustomPacketPayload {

    public static final Type<SuspiciousChunkPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "suspicious_chunk"));

    public static final StreamCodec<FriendlyByteBuf, SuspiciousChunkPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.batchId, 64);
                        buf.writeVarInt(p.chunkIndex);
                        buf.writeVarInt(p.totalChunks);
                        buf.writeByteArray(p.encryptedFindings);
                    },
                    buf -> new SuspiciousChunkPayload(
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
}
