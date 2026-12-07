package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S packet sent by the client when auto-authorization is enabled (password encrypted with session AES-GCM key).
 */
public record AutoLoginPayload(byte[] encryptedPassword) implements CustomPacketPayload {
    public static final Type<AutoLoginPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "auto_login"));

    public static final StreamCodec<FriendlyByteBuf, AutoLoginPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeByteArray(payload.encryptedPassword),
                    buf -> new AutoLoginPayload(buf.readByteArray(1024))
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
