package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * C2S packet sent from the /adm dashboard screen (strictly verified for OP level 4 on server).
 */
public record AdminActionPayload(
        String action,
        String target,
        String arg1,
        String arg2
) implements CustomPacketPayload {

    public static final Type<AdminActionPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "admin_action"));

    public static final StreamCodec<FriendlyByteBuf, AdminActionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeUtf(p.action, 32);
                        buf.writeUtf(p.target, 128);
                        buf.writeUtf(p.arg1, 256);
                        buf.writeUtf(p.arg2, 256);
                    },
                    buf -> new AdminActionPayload(
                            buf.readUtf(32),
                            buf.readUtf(128),
                            buf.readUtf(256),
                            buf.readUtf(256)
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
