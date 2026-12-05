package dev.minebending.network;

import dev.minebending.Minebending;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Server tells nearby clients to play a one-shot bending effect. The particles are generated on each client, so one
 * tiny packet becomes hundreds of particles without network or server cost.
 */
public record FxPayload(Kind kind, Vec3 pos, Vec3 dir) implements CustomPacketPayload {
    public enum Kind {
        BURST, STEAM, NOVA, OVERHEAT,
        AIR_BLAST, AIR_JUMP, TORNADO, AIR_DEFLECT, AIR_EXHAUSTED,  // air
        WATER_SPLASH, WATER_DRAW, WATER_WAVE, WATER_FREEZE, // water
        LIGHTNING_IMPACT, LIGHTNING_FIZZLE, LIGHTNING_OVERLOAD, // fire: lightning
        TORNADO_END                                             // air: a channelled tornado dies down (TORNADO = position update)
    }

    public static final Type<FxPayload> TYPE = new Type<>(Minebending.id("fx"));
    public static final StreamCodec<FriendlyByteBuf, FxPayload> CODEC = StreamCodec.of(FxPayload::write, FxPayload::read);
    private static final double RANGE = 96;

    private static void write(FriendlyByteBuf buf, FxPayload p) {
        buf.writeByte(p.kind.ordinal());
        Vec3.STREAM_CODEC.encode(buf, p.pos);
        Vec3.STREAM_CODEC.encode(buf, p.dir);
    }

    private static FxPayload read(FriendlyByteBuf buf) {
        int k = buf.readByte();
        Kind[] kinds = Kind.values();
        if (k < 0 || k >= kinds.length) throw new IllegalArgumentException("bad fx payload");
        return new FxPayload(kinds[k], Vec3.STREAM_CODEC.decode(buf), Vec3.STREAM_CODEC.decode(buf));
    }

    public static void send(ServerLevel level, Kind kind, Vec3 pos, Vec3 dir) {
        FxPayload p = new FxPayload(kind, pos, Double.isFinite(dir.x) ? dir : Vec3.ZERO);
        for (ServerPlayer player : PlayerLookup.around(level, pos, RANGE)) {
            if (ServerPlayNetworking.canSend(player, TYPE)) ServerPlayNetworking.send(player, p);
        }
    }

    @Override
    public Type<? extends CustomPacketPayload> type() { return TYPE; }
}
