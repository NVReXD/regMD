package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C packet requesting the client to send its loaded mods (name, file, SHA-256).
 */
public record ModListRequestPayload(String requestId) implements CustomPacketPayload {
    public static final Type<ModListRequestPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "mod_list_request"));

    public static final StreamCodec<FriendlyByteBuf, ModListRequestPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeUtf(payload.requestId, 64),
                    buf -> new ModListRequestPayload(buf.readUtf(64))
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
