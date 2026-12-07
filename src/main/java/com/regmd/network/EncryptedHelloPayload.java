package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S encrypted handshake packet containing the client's X25519 public key
 * and AES-256-GCM encrypted (challenge + HWID + suspicious class findings).
 */
public record EncryptedHelloPayload(
        byte[] clientPublicKey,
        byte[] encryptedData
) implements CustomPacketPayload {
    public static final Type<EncryptedHelloPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "encrypted_hello"));

    public static final StreamCodec<FriendlyByteBuf, EncryptedHelloPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeByteArray(payload.clientPublicKey);
                        buf.writeByteArray(payload.encryptedData);
                    },
                    buf -> new EncryptedHelloPayload(
                            buf.readByteArray(256),
                            buf.readByteArray(28000)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
