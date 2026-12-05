package dev.minebending.bending;

import dev.minebending.air.AirBending;
import dev.minebending.earth.EarthBending;
import dev.minebending.fire.FireBending;
import dev.minebending.network.BendingHudPayload;
import dev.minebending.network.BendingHudPayload.Cooldown;
import dev.minebending.network.BendingHudPayload.Meter;
import dev.minebending.network.BendingHudPayload.MeterKind;
import dev.minebending.water.WaterBending;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

/**
 * Feeds each bender's HUD (see {@link BendingHudPayload}). Reads the element state classes, never changes them. A
 * packet goes out only when something differs from what the client can work out itself (it counts cooldowns down
 * locally), and at most every {@link #MIN_INTERVAL} ticks per player.
 */
public final class BendingHud {
    public static final int MIN_INTERVAL = 2;

    private record Sent(BendingHudPayload payload, long tick) {}

    private static final Map<UUID, Sent> SENT = new HashMap<>();

    private BendingHud() {}

    public static void init() {
        PayloadTypeRegistry.clientboundPlay().register(BendingHudPayload.TYPE, BendingHudPayload.CODEC);
        ServerTickEvents.END_SERVER_TICK.register(BendingHud::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> SENT.remove(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> SENT.clear());
    }

    private static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Sent last = SENT.get(player.getUUID());
            if (last != null && now - last.tick < MIN_INTERVAL) continue;
            if (!ServerPlayNetworking.canSend(player, BendingHudPayload.TYPE)) continue;
            BendingHudPayload payload = snapshot(player);
            if (!shouldSend(last == null ? null : last.payload, last == null ? 0 : (int) (now - last.tick), payload)) continue;
            SENT.put(player.getUUID(), new Sent(payload, now));
            ServerPlayNetworking.send(player, payload);
        }
    }

    /**
     * Does the client need {@code next}, given it got {@code last} {@code elapsed} ticks ago? Meters must match
     * exactly; cooldowns may have counted down by {@code elapsed} (one tick of slack).
     */
    public static boolean shouldSend(BendingHudPayload last, int elapsed, BendingHudPayload next) {
        if (last == null) return !next.isEmpty();
        if (!last.meters().equals(next.meters())) return true;
        Map<String, Cooldown> predicted = new HashMap<>();
        for (Cooldown c : last.cooldowns()) {
            if (c.remaining() - elapsed > 0) predicted.put(c.move(), c);
        }
        if (predicted.size() != next.cooldowns().size()) return true;
        for (Cooldown c : next.cooldowns()) {
            Cooldown old = predicted.get(c.move());
            if (old == null || old.total() != c.total() || Math.abs(old.remaining() - elapsed - c.remaining()) > 1) return true;
        }
        return false;
    }

    /** What this player's HUD should show right now. Empty when they don't bend. */
    public static BendingHudPayload snapshot(ServerPlayer player) {
        Element element = BendingAttachments.element(player);
        if (element == null) return BendingHudPayload.EMPTY;
        List<Cooldown> cooldowns = new ArrayList<>();
        Cooldowns.forEachActive(player.getUUID(), player.level().getGameTime(),
                (move, remaining, total) -> cooldowns.add(new Cooldown(move, remaining, total)));
        cooldowns.sort(Comparator.comparing(Cooldown::move));
        List<Meter> meters = new ArrayList<>();
        switch (element) {
            case FIRE -> {
                meters.add(new Meter(MeterKind.HEAT, FireBending.heat(player), FireBending.FLAME_MAX_HEAT,
                        FireBending.flaming(player), FireBending.overheatTicks(player)));
                meters.add(new Meter(MeterKind.JET_FUEL, Math.max(0, FireBending.fuel(player)), FireBending.JET_FUEL,
                        FireBending.jetting(player), 0));
                int held = FireBending.lightningHeldTicks(player);
                int needed = FireBending.lightningChargeTicks(player.level());
                meters.add(new Meter(MeterKind.LIGHTNING, Math.clamp(held, 0, needed), needed, held >= 0, 0));
            }
            case AIR -> {
                meters.add(new Meter(MeterKind.AIR_SHIELD, AirBending.stamina(player), AirBending.SHIELD_MAX_STAMINA,
                        AirBending.shielding(player), AirBending.exhaustedTicks(player)));
                meters.add(new Meter(MeterKind.AIR_JUMPS, AirBending.jumps(player), AirBending.JUMP_CHARGES, false, 0));
            }
            case WATER -> {
                meters.add(new Meter(MeterKind.WATER_SHIELD, WaterBending.stamina(player), WaterBending.SHIELD_MAX,
                        WaterBending.shielding(player), WaterBending.exhaustedTicks(player)));
                int orbs = 0;
                for (InteractionHand hand : InteractionHand.values()) if (WaterBending.heldOrb(player, hand) != null) orbs++;
                meters.add(new Meter(MeterKind.WATER_ORBS, orbs, 2, false, 0));
            }
            case EARTH -> {
                int blocks = 0;
                for (InteractionHand hand : InteractionHand.values()) if (EarthBending.heldBlock(player, hand) != null) blocks++;
                meters.add(new Meter(MeterKind.EARTH_BLOCKS, blocks, 2, false, 0));
            }
        }
        return new BendingHudPayload(List.copyOf(cooldowns), List.copyOf(meters));
    }

    public static void clearAll() { SENT.clear(); }
}
