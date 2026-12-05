package dev.minebending.bending;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-player move cooldowns in server ticks (not saved; a relog resets them, which is fine). */
public final class Cooldowns {
    private static final Map<UUID, Map<String, Long>> READY_AT = new HashMap<>();
    /** Length of the last cooldown started per move (read-only bookkeeping for the HUD). */
    private static final Map<UUID, Map<String, Integer>> TOTAL = new HashMap<>();

    private Cooldowns() {}

    /** True (and starts the cooldown) if the move is ready; false if still cooling down. */
    public static boolean tryUse(UUID player, String move, long now, int cooldownTicks) {
        Map<String, Long> moves = READY_AT.computeIfAbsent(player, k -> new HashMap<>());
        Long ready = moves.get(move);
        if (ready != null && now < ready) return false;
        moves.put(move, now + cooldownTicks);
        TOTAL.computeIfAbsent(player, k -> new HashMap<>()).put(move, cooldownTicks);
        return true;
    }

    /** Is the move off cooldown (without starting it)? */
    public static boolean ready(UUID player, String move, long now) {
        Map<String, Long> moves = READY_AT.get(player);
        Long ready = moves == null ? null : moves.get(move);
        return ready == null || now >= ready;
    }

    /** Moves of this player still cooling down: move key, ticks remaining, cooldown length (for the HUD). */
    public static void forEachActive(UUID player, long now, ActiveConsumer consumer) {
        Map<String, Long> moves = READY_AT.get(player);
        if (moves == null) return;
        Map<String, Integer> totals = TOTAL.getOrDefault(player, Map.of());
        for (Map.Entry<String, Long> e : moves.entrySet()) {
            long remaining = e.getValue() - now;
            if (remaining <= 0) continue;
            int total = Math.max((int) remaining, totals.getOrDefault(e.getKey(), (int) remaining));
            consumer.accept(e.getKey(), (int) remaining, total);
        }
    }

    @FunctionalInterface
    public interface ActiveConsumer {
        void accept(String move, int remaining, int total);
    }

    public static void clear(UUID player) {
        READY_AT.remove(player);
        TOTAL.remove(player);
    }

    public static void clearAll() {
        READY_AT.clear();
        TOTAL.clear();
    }
}
