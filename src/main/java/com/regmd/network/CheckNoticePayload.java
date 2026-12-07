package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * S2C packet notifying a player about a cheat check with optional Discord voice link and 3-minute countdown.
 */
public record CheckNoticePayload(
        boolean active,
        String moderatorName,
        String details,
        String discordUrl,
        int remainingSeconds,
        boolean isModerator
) implements CustomPacketPayload {

    public static final Type<CheckNoticePayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "check_notice"));

    public static final StreamCodec<FriendlyByteBuf, CheckNoticePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, p) -> {
                        buf.writeBoolean(p.active);
                        buf.writeUtf(p.moderatorName, 64);
                        buf.writeUtf(p.details, 256);
                        buf.writeUtf(p.discordUrl, 256);
                        buf.writeVarInt(p.remainingSeconds);
                        buf.writeBoolean(p.isModerator);
                    },
                    buf -> new CheckNoticePayload(
                            buf.readBoolean(),
                            buf.readUtf(64),
                            buf.readUtf(256),
                            buf.readUtf(256),
                            buf.readVarInt(),
                            buf.readBoolean()
                    )
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
