package dev.minebending.network;

import dev.minebending.Minebending;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

/**
 * Client asks the server to perform a bending move. Sent for VR gestures and for desktop keybinds alike; the
 * server validates everything (element, cooldown, reach, block rules).
 *
 * @param action    what to do
 * @param hand      which hand did it
 * @param origin    where the move is aimed from (VR: hand position, desktop: eye position), world coordinates
 * @param direction aim direction (VR: hand pointing direction, desktop: look direction), normalized
 * @param velocity  THROW only: hand velocity in m/s (desktop sends a fixed speed along the look direction)
 */
public record BendPayload(Action action, InteractionHand hand, Vec3 origin, Vec3 direction, Vec3 velocity) implements CustomPacketPayload {
    public enum Action {
        LIFT, THROW, DROP, PILLAR, WALL,                                  // earth
        FIRE_BLAST, FLAME_START, FLAME_STOP, JETS_START, JETS_STOP, NOVA, // fire
        AIR_BLAST, AIR_JUMP, SHIELD_START, SHIELD_STOP, TORNADO,          // air
        WATER_DRAW, WATER_THROW, WATER_DROP, WAVE, FREEZE, WATER_SHIELD_START, WATER_SHIELD_STOP, // water
        LIGHTNING_CHARGE, LIGHTNING_CANCEL, LIGHTNING_STRIKE, // fire: lightning
        LIGHTNING_CALL_DOWN, LIGHTNING_BURST, REDIRECT_START, REDIRECT_STOP,  // fire: advanced lightning
        TORNADO_STOP, GLIDER_BOOST, GLIDER_CLOSE              // air: channelled tornado (TORNADO starts it), glider
    }

    public static final Type<BendPayload> TYPE = new Type<>(Minebending.id("bend"));
    public static final StreamCodec<FriendlyByteBuf, BendPayload> CODEC = StreamCodec.of(BendPayload::write, BendPayload::read);

    private static void write(FriendlyByteBuf buf, BendPayload p) {
        buf.writeByte(p.action.ordinal());
        buf.writeByte(p.hand.ordinal());
        Vec3.STREAM_CODEC.encode(buf, p.origin);
        Vec3.STREAM_CODEC.encode(buf, p.direction);
        Vec3.STREAM_CODEC.encode(buf, p.velocity);
    }

    private static BendPayload read(FriendlyByteBuf buf) {
        Action[] actions = Action.values();
        int a = buf.readByte();
        int h = buf.readByte();
        if (a < 0 || a >= actions.length || h < 0 || h > 1) throw new IllegalArgumentException("bad bend payload");
        return new BendPayload(actions[a], InteractionHand.values()[h],
                Vec3.STREAM_CODEC.decode(buf), Vec3.STREAM_CODEC.decode(buf), Vec3.STREAM_CODEC.decode(buf));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
