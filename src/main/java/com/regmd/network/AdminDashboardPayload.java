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
 * S2C snapshot sent to OP level 4 players when opening or refreshing /adm.
 */
public record AdminDashboardPayload(
        double tps,
        double mspt,
        List<PlayerRow> players,
        List<AlertRow> alerts,
        List<BanRow> bans
) implements CustomPacketPayload {

    public static final Type<AdminDashboardPayload> TYPE =
            new Type<>(Identifier.fromNamespaceAndPath(RegMdMod.MOD_ID, "admin_dashboard"));

    public static final StreamCodec<FriendlyByteBuf, AdminDashboardPayload> STREAM_CODEC =
            StreamCodec.of(AdminDashboardPayload::write, AdminDashboardPayload::read);

    private static void write(FriendlyByteBuf buf, AdminDashboardPayload p) {
        buf.writeDouble(p.tps);
        buf.writeDouble(p.mspt);

        buf.writeVarInt(p.players.size());
        for (PlayerRow r : p.players) {
            buf.writeUUID(r.uuid);
            buf.writeUtf(r.name, 64);
            buf.writeVarInt(r.ping);
            buf.writeUtf(r.hwidShort, 32);
            buf.writeUtf(r.prefix, 64);
            buf.writeUtf(r.nickColor, 32);
            buf.writeBoolean(r.vanished);
            buf.writeBoolean(r.hideInTab);
            buf.writeVarInt(r.alertCount);
        }

        buf.writeVarInt(p.alerts.size());
        for (AlertRow a : p.alerts) {
            buf.writeUtf(a.playerName, 64);
            buf.writeLong(a.timestamp);
            buf.writeUtf(a.preview, 256);
            buf.writeVarInt(a.totalFindings);
        }

        buf.writeVarInt(p.bans.size());
        for (BanRow b : p.bans) {
            buf.writeUtf(b.hwidShort, 32);
            buf.writeUtf(b.fullHwid, 128);
            buf.writeUtf(b.usernames, 256);
            buf.writeUtf(b.reason, 256);
        }
    }

    private static AdminDashboardPayload read(FriendlyByteBuf buf) {
        double tps = buf.readDouble();
        double mspt = buf.readDouble();

        int pCount = buf.readVarInt();
        List<PlayerRow> players = new ArrayList<>(pCount);
        for (int i = 0; i < pCount; i++) {
            players.add(new PlayerRow(
                    buf.readUUID(),
                    buf.readUtf(64),
                    buf.readVarInt(),
                    buf.readUtf(32),
                    buf.readUtf(64),
                    buf.readUtf(32),
                    buf.readBoolean(),
                    buf.readBoolean(),
                    buf.readVarInt()
            ));
        }

        int aCount = buf.readVarInt();
        List<AlertRow> alerts = new ArrayList<>(aCount);
        for (int i = 0; i < aCount; i++) {
            alerts.add(new AlertRow(
                    buf.readUtf(64),
                    buf.readLong(),
                    buf.readUtf(256),
                    buf.readVarInt()
            ));
        }

        int bCount = buf.readVarInt();
        List<BanRow> bans = new ArrayList<>(bCount);
        for (int i = 0; i < bCount; i++) {
            bans.add(new BanRow(
                    buf.readUtf(32),
                    buf.readUtf(128),
                    buf.readUtf(256),
                    buf.readUtf(256)
            ));
        }

        return new AdminDashboardPayload(tps, mspt, players, alerts, bans);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public record PlayerRow(
            UUID uuid,
            String name,
            int ping,
            String hwidShort,
            String prefix,
            String nickColor,
            boolean vanished,
            boolean hideInTab,
            int alertCount
    ) {
    }

    public record AlertRow(String playerName, long timestamp, String preview, int totalFindings) {
    }

    public record BanRow(String hwidShort, String fullHwid, String usernames, String reason) {
    }
}
