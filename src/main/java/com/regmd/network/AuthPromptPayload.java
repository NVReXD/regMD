package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C packet sent on join containing registration status, server X25519 public key, and random challenge.
 */
public record AuthPromptPayload(
        boolean registered,
        byte[] serverPublicKey,
        byte[] challenge
) implements CustomPacketPayload {
    public static final Type<AuthPromptPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "auth_prompt"));

    public static final StreamCodec<FriendlyByteBuf, AuthPromptPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeBoolean(payload.registered);
                        buf.writeByteArray(payload.serverPublicKey);
                        buf.writeByteArray(payload.challenge);
                    },
                    buf -> new AuthPromptPayload(
                            buf.readBoolean(),
                            buf.readByteArray(256),
                            buf.readByteArray(64)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
