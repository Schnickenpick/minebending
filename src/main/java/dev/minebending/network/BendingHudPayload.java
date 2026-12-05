package dev.minebending.network;

import dev.minebending.Minebending;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server tells a bender what their bending HUD should show: moves still cooling down and the meters of their element
 * (heat, fuel, lightning charge, shield stamina, jump charges, held orbs/blocks). Sent only to that player, only when
 * something changed (the client counts cooldowns down by itself between packets).
 */
public record BendingHudPayload(List<Cooldown> cooldowns, List<Meter> meters) implements CustomPacketPayload {
    /** A move cooling down: cooldown key as used by {@code Cooldowns} (e.g. "fire_nova"), ticks left, full length. */
    public record Cooldown(String move, int remaining, int total) {}

    public enum MeterKind { HEAT, JET_FUEL, LIGHTNING, AIR_SHIELD, AIR_JUMPS, WATER_SHIELD, WATER_ORBS, EARTH_BLOCKS }

    /**
     * @param value       current amount, 0..max
     * @param active      in use right now (flaming, jetting, shielding, charging)
     * @param lockedTicks overheated / exhausted: ticks until it can be used again (0 = usable)
     */
    public record Meter(MeterKind kind, int value, int max, boolean active, int lockedTicks) {}

    public static final BendingHudPayload EMPTY = new BendingHudPayload(List.of(), List.of());
    public static final Type<BendingHudPayload> TYPE = new Type<>(Minebending.id("hud"));
    public static final StreamCodec<FriendlyByteBuf, BendingHudPayload> CODEC = StreamCodec.of(BendingHudPayload::write, BendingHudPayload::read);
    private static final int MAX_ENTRIES = 32, MAX_KEY = 64;

    public boolean isEmpty() { return cooldowns.isEmpty() && meters.isEmpty(); }

    private static void write(FriendlyByteBuf buf, BendingHudPayload p) {
        buf.writeVarInt(p.cooldowns.size());
        for (Cooldown c : p.cooldowns) {
            buf.writeUtf(c.move, MAX_KEY);
            buf.writeVarInt(c.remaining);
            buf.writeVarInt(c.total);
        }
        buf.writeVarInt(p.meters.size());
        for (Meter m : p.meters) {
            buf.writeByte(m.kind.ordinal());
            buf.writeVarInt(m.value);
            buf.writeVarInt(m.max);
            buf.writeBoolean(m.active);
            buf.writeVarInt(m.lockedTicks);
        }
    }

    private static BendingHudPayload read(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        if (n < 0 || n > MAX_ENTRIES) throw new IllegalArgumentException("bad hud payload");
        List<Cooldown> cooldowns = new ArrayList<>(n);
        for (int i = 0; i < n; i++) cooldowns.add(new Cooldown(buf.readUtf(MAX_KEY), buf.readVarInt(), buf.readVarInt()));
        int m = buf.readVarInt();
        if (m < 0 || m > MAX_ENTRIES) throw new IllegalArgumentException("bad hud payload");
        MeterKind[] kinds = MeterKind.values();
        List<Meter> meters = new ArrayList<>(m);
        for (int i = 0; i < m; i++) {
            int k = buf.readByte();
            if (k < 0 || k >= kinds.length) throw new IllegalArgumentException("bad hud payload");
            meters.add(new Meter(kinds[k], buf.readVarInt(), buf.readVarInt(), buf.readBoolean(), buf.readVarInt()));
        }
        return new BendingHudPayload(List.copyOf(cooldowns), List.copyOf(meters));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
