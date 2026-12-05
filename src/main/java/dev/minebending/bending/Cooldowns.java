package dev.minebending.bending;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Per-player move cooldowns in server ticks (not saved; a relog resets them, which is fine). */
public final class Cooldowns {
    private static final Map<UUID, Map<String, Long>> READY_AT = new HashMap<>();

    private Cooldowns() {}

    /** True (and starts the cooldown) if the move is ready; false if still cooling down. */
    public static boolean tryUse(UUID player, String move, long now, int cooldownTicks) {
        Map<String, Long> moves = READY_AT.computeIfAbsent(player, k -> new HashMap<>());
        Long ready = moves.get(move);
        if (ready != null && now < ready) return false;
        moves.put(move, now + cooldownTicks);
        return true;
    }

    /** Is the move off cooldown (without starting it)? */
    public static boolean ready(UUID player, String move, long now) {
        Map<String, Long> moves = READY_AT.get(player);
        Long ready = moves == null ? null : moves.get(move);
        return ready == null || now >= ready;
    }

    public static void clear(UUID player) { READY_AT.remove(player); }

    public static void clearAll() { READY_AT.clear(); }
}
