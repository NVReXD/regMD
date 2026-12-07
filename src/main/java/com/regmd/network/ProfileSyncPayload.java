package com.regmd.network;

import com.regmd.RegMdMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * S2C packet syncing player prefixes, nick colors, and vanish states to clients.
 */
public record ProfileSyncPayload(List<Entry> entries) implements CustomPacketPayload {
    public static final Type<ProfileSyncPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "profile_sync"));

    public static final StreamCodec<FriendlyByteBuf, ProfileSyncPayload> STREAM_CODEC =
            StreamCodec.of(ProfileSyncPayload::write, ProfileSyncPayload::read);

    private static void write(FriendlyByteBuf buf, ProfileSyncPayload payload) {
        buf.writeVarInt(payload.entries.size());
        for (Entry e : payload.entries) {
            buf.writeUUID(e.uuid());
            buf.writeUtf(e.prefix(), 64);
            buf.writeUtf(e.nickColor(), 32);
            buf.writeBoolean(e.vanished());
            buf.writeBoolean(e.hideInTab());
        }
    }

    private static ProfileSyncPayload read(FriendlyByteBuf buf) {
        int count = Math.min(buf.readVarInt(), 1024);
        List<Entry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(new Entry(
                    buf.readUUID(),
                    buf.readUtf(64),
                    buf.readUtf(32),
                    buf.readBoolean(),
                    buf.readBoolean()
            ));
        }
        return new ProfileSyncPayload(entries);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record Entry(UUID uuid, String prefix, String nickColor, boolean vanished, boolean hideInTab) {
    }
}
