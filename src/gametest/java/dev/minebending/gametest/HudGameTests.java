package dev.minebending.gametest;

import dev.minebending.air.AirBending;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.BendingHud;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireBending;
import dev.minebending.network.BendingHudPayload;
import dev.minebending.network.BendingHudPayload.Cooldown;
import dev.minebending.network.BendingHudPayload.Meter;
import dev.minebending.network.BendingHudPayload.MeterKind;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** The bending HUD's server side: what goes into {@link BendingHudPayload} and when it is (re)sent. */
public class HudGameTests {
    private static void floor(GameTestHelper h) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 1, z, Blocks.STONE);
    }

    private static ServerPlayer bender(GameTestHelper h, @Nullable Element element) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(4.5, 2, 4.5)));
        if (element != null) p.setAttached(BendingAttachments.ELEMENT, element);
        return p;
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) throw h.assertionException(Component.literal(message));
    }

    private static @Nullable Cooldown cooldown(BendingHudPayload p, String move) {
        for (Cooldown c : p.cooldowns()) if (c.move().equals(move)) return c;
        return null;
    }

    private static @Nullable Meter meter(BendingHudPayload p, MeterKind kind) {
        for (Meter m : p.meters()) if (m.kind() == kind) return m;
        return null;
    }

    @GameTest
    public void noElementMeansEmptyHud(GameTestHelper h) {
        ServerPlayer p = bender(h, null);
        BendingHudPayload s = BendingHud.snapshot(p);
        check(h, s.isEmpty(), "non-bender gets an empty HUD");
        check(h, !BendingHud.shouldSend(null, 0, s), "nothing sent to a non-bender who never had a HUD");
        h.succeed();
    }

    @GameTest(maxTicks = 40)
    public void novaCooldownAndFireMeters(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE);
        BendingHudPayload before = BendingHud.snapshot(p);
        check(h, before.cooldowns().isEmpty(), "no cooldowns yet");
        Meter heat = meter(before, MeterKind.HEAT), fuel = meter(before, MeterKind.JET_FUEL), charge = meter(before, MeterKind.LIGHTNING);
        check(h, heat != null && heat.value() == 0 && heat.max() == FireBending.FLAME_MAX_HEAT, "cold heat meter: " + heat);
        check(h, fuel != null && fuel.value() == FireBending.JET_FUEL, "full fuel: " + fuel);
        check(h, charge != null && !charge.active(), "not charging: " + charge);
        h.runAfterDelay(2, () -> {
            check(h, FireBending.nova(p), "nova fires");
            BendingHudPayload s = BendingHud.snapshot(p);
            Cooldown c = cooldown(s, "fire_nova");
            check(h, c != null && c.total() == FireBending.NOVA_COOLDOWN && c.remaining() > FireBending.NOVA_COOLDOWN - 3
                    && c.remaining() <= FireBending.NOVA_COOLDOWN, "nova cooldown in HUD: " + c);
            check(h, BendingHud.shouldSend(before, 2, s), "new cooldown is sent");
        });
        h.runAfterDelay(8, () -> {
            check(h, FireBending.lightningCharge(p), "lightning charge starts");
            Meter m = meter(BendingHud.snapshot(p), MeterKind.LIGHTNING);
            check(h, m != null && m.active() && m.max() == FireBending.lightningChargeTicks(h.getLevel()), "charging shows: " + m);
            FireBending.lightningCancel(p);
            h.succeed();
        });
    }

    @GameTest(maxTicks = 40)
    public void airJumpUsesAChargeAndStartsCooldown(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR);
        h.runAfterDelay(2, () -> {
            Meter jumps = meter(BendingHud.snapshot(p), MeterKind.AIR_JUMPS);
            check(h, jumps != null && jumps.value() == AirBending.JUMP_CHARGES, "all jumps ready: " + jumps);
            check(h, AirBending.jump(p, new Vec3(0, 0, 1)), "jump");
            BendingHudPayload s = BendingHud.snapshot(p);
            Meter after = meter(s, MeterKind.AIR_JUMPS);
            check(h, after != null && after.value() == AirBending.JUMP_CHARGES - 1, "one jump used: " + after);
            Cooldown c = cooldown(s, "air_jump");
            check(h, c != null && c.total() == AirBending.JUMP_COOLDOWN, "jump cooldown: " + c);
            Meter shield = meter(s, MeterKind.AIR_SHIELD);
            check(h, shield != null && shield.value() == AirBending.SHIELD_MAX_STAMINA && !shield.active(), "shield idle: " + shield);
            h.succeed();
        });
    }

    @GameTest
    public void unchangedHudIsNotResent(GameTestHelper h) {
        List<Meter> meters = List.of(new Meter(MeterKind.HEAT, 0, 80, false, 0));
        BendingHudPayload a = new BendingHudPayload(List.of(new Cooldown("fire_nova", 50, 60)), meters);
        // 4 ticks later the client has counted down to 46 by itself: nothing to send
        check(h, !BendingHud.shouldSend(a, 4, new BendingHudPayload(List.of(new Cooldown("fire_nova", 46, 60)), meters)), "countdown predicted");
        // expired cooldown dropped on both sides
        check(h, !BendingHud.shouldSend(new BendingHudPayload(List.of(new Cooldown("fire_nova", 3, 60)), meters), 4,
                new BendingHudPayload(List.of(), meters)), "expiry predicted");
        check(h, BendingHud.shouldSend(a, 4, new BendingHudPayload(List.of(new Cooldown("fire_nova", 46, 60)),
                List.of(new Meter(MeterKind.HEAT, 5, 80, true, 0)))), "meter change sent");
        check(h, BendingHud.shouldSend(a, 4, new BendingHudPayload(List.of(), meters)), "cleared cooldown sent");
        check(h, BendingHud.shouldSend(a, 4, BendingHudPayload.EMPTY), "lost element sent");
        h.succeed();
    }

    @GameTest
    public void payloadSurvivesTheWire(GameTestHelper h) {
        BendingHudPayload a = new BendingHudPayload(
                List.of(new Cooldown("fire_blast_main", 12, 20), new Cooldown("fire_lightning", 99, 100)),
                List.of(new Meter(MeterKind.HEAT, 40, 80, true, 0), new Meter(MeterKind.AIR_SHIELD, 0, 100, false, 37)));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        BendingHudPayload.CODEC.encode(buf, a);
        BendingHudPayload b = BendingHudPayload.CODEC.decode(buf);
        check(h, a.equals(b), "round trip: " + a + " -> " + b);
        check(h, buf.readableBytes() == 0, "no leftover bytes");
        h.succeed();
    }
}
