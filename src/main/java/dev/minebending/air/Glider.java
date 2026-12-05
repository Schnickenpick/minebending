package dev.minebending.air;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Cooldowns;
import dev.minebending.bending.Element;
import dev.minebending.network.FxPayload;
import dev.minebending.registry.ModItems;
import dev.minebending.vr.ServerVr;
import net.fabricmc.fabric.api.entity.event.v1.EntityElytraEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * Aang's glider. Gliding is vanilla elytra flight (fall flying): Fabric's {@link EntityElytraEvents#CUSTOM} grants it
 * to anyone holding the glider staff in either hand, so starting (jump in mid-air), the flight physics, collisions
 * and fall damage all behave exactly like an elytra and stay server-validated.
 *
 * <p>Airbenders glide better: the client lifts them a little (slower sink, see {@link #tune}), they can push a gust
 * behind them for a burst of speed ({@link #boost}), and their glider never wears out. Everyone else sinks a bit
 * faster, slows down a bit sooner and wears the glider like an elytra (one durability per second).
 */
public final class Glider {
    public static final int DURABILITY = 400;            // ~20 minutes of gliding for non-airbenders
    public static final int BOOST_COOLDOWN = 20;
    public static final double BOOST_SPEED = 0.9;        // blocks/tick added along the look direction
    public static final double BOOST_MAX_SPEED = 2.2;

    // client-side tuning on top of the vanilla elytra physics (per tick)
    public static final double AIR_LIFT = 0.008;         // airbenders: cancels ~40 % of the glide sink
    public static final double PLAIN_SINK = 0.004;       // non-airbenders: sink a little faster...
    public static final double PLAIN_DRAG = 0.995;       // ...and lose horizontal speed a little sooner

    private Glider() {}

    public static void init() {
        EntityElytraEvents.CUSTOM.register(Glider::useGlider);
    }

    /**
     * Elytra hook. Called from {@code canGlide} (tick=false) and every 20 gliding ticks on the server (tick=true, where
     * vanilla would damage the elytra). Returns true if the held glider carries the entity.
     */
    public static boolean useGlider(LivingEntity entity, boolean tick) {
        InteractionHand hand = gliderHand(entity);
        if (hand == null) return false;
        if (tick) {
            if (wearsVanillaGlider(entity)) return false;          // an elytra is worn too: vanilla wears that instead
            if (!isAirbender(entity)) {
                entity.getItemInHand(hand).hurtAndBreak(1, entity, hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
            }
        }
        return true;
    }

    /** The hand holding a usable glider (main hand first), or null. */
    public static @Nullable InteractionHand gliderHand(LivingEntity entity) {
        for (InteractionHand hand : InteractionHand.values()) {
            ItemStack stack = entity.getItemInHand(hand);
            if (stack.is(ModItems.GLIDER) && !stack.nextDamageWillBreak()) return hand;
        }
        return null;
    }

    public static boolean holdsGlider(LivingEntity entity) { return gliderHand(entity) != null; }

    /** Gliding on the glider staff right now (not on an elytra alone). */
    public static boolean isGliding(LivingEntity entity) { return entity.isFallFlying() && holdsGlider(entity); }

    private static boolean wearsVanillaGlider(LivingEntity entity) {
        for (EquipmentSlot slot : EquipmentSlot.VALUES) {
            if (LivingEntity.canGlideUsing(entity.getItemBySlot(slot), slot)) return true;
        }
        return false;
    }

    private static boolean isAirbender(LivingEntity entity) {
        return entity instanceof Player p && BendingAttachments.is(p, Element.AIR);
    }

    /**
     * Glider physics on top of vanilla elytra flight, applied by the client to its own player every tick while
     * {@link #isGliding}. Airbenders float (slower sink), everyone else sinks and slows a little faster.
     */
    public static Vec3 tune(Vec3 v, boolean airbender) {
        if (airbender) return v.y < 0 ? new Vec3(v.x, Math.min(0, v.y + AIR_LIFT), v.z) : v;
        return new Vec3(v.x * PLAIN_DRAG, v.y - PLAIN_SINK, v.z * PLAIN_DRAG);
    }

    /** Airbenders: a gust behind the glider pushes them forward (where they look). */
    public static boolean boost(ServerPlayer player, Vec3 direction) {
        if (!AirBending.canBend(player) || !isGliding(player)) return false;
        ServerLevel level = player.level();
        if (!Cooldowns.tryUse(player.getUUID(), "glider_boost", level.getGameTime(), BOOST_COOLDOWN)) return false;
        Vec3 dir = direction.lengthSqr() > 1e-6 && Double.isFinite(direction.x + direction.y + direction.z)
                ? direction.normalize() : player.getLookAngle();
        Vec3 v = player.getDeltaMovement().add(dir.scale(BOOST_SPEED));
        if (v.length() > BOOST_MAX_SPEED) v = v.normalize().scale(BOOST_MAX_SPEED);
        player.setDeltaMovement(v);
        player.hurtMarked = true;
        player.resetFallDistance();

        Vec3 behind = player.position().add(0, player.getBbHeight() / 2, 0).subtract(dir.scale(1.0));
        level.playSound(null, behind.x, behind.y, behind.z, SoundEvents.WIND_CHARGE_BURST, SoundSource.PLAYERS, 0.7f, 1.3f);
        level.playSound(null, behind.x, behind.y, behind.z, SoundEvents.BREEZE_JUMP, SoundSource.PLAYERS, 0.6f, 1.2f);
        FxPayload.send(level, FxPayload.Kind.AIR_BLAST, behind, dir.scale(-1));
        ServerVr.haptic(player, InteractionHand.MAIN_HAND, 0.1f);
        ServerVr.haptic(player, InteractionHand.OFF_HAND, 0.1f);
        return true;
    }

    /** Fold the glider in mid-air (VR: arms brought in). Anyone gliding on the staff. */
    public static boolean close(ServerPlayer player) {
        if (!isGliding(player)) return false;
        player.stopFallFlying();
        return true;
    }
}
