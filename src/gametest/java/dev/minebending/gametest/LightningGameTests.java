package dev.minebending.gametest;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireBending;
import dev.minebending.registry.ModEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Lightning: charge rules, strike, chaining, water conduction, overload. (Mock players are creative: no self-damage checks.) */
public class LightningGameTests {
    /** 16x8x16 of air: the 11x11 test floors would spill out of the default 8x8 area into neighbouring tests. */
    private static final String ARENA = "minebending-gametest:arena";

    private static void floor(GameTestHelper h) {
        for (int x = 0; x < 11; x++) for (int z = 0; z < 11; z++) h.setBlock(x, 1, z, Blocks.STONE);
    }

    private static ServerPlayer bender(GameTestHelper h, Element element, double x, double z) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(x, 2, z)));
        if (element != null) p.setAttached(BendingAttachments.ELEMENT, element);
        return p;
    }

    private static Pig pig(GameTestHelper h, int x, int z) {
        Pig pig = h.spawn(EntityTypes.PIG, new BlockPos(x, 2, z));
        pig.setNoAi(true);
        return pig;
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) throw h.assertionException(Component.literal(message));
    }

    private static Vec3 at(ServerPlayer p, Pig pig) {
        return pig.position().add(0, pig.getBbHeight() / 2, 0).subtract(p.getEyePosition()).normalize();
    }

    private static int charge(GameTestHelper h) { return FireBending.lightningChargeTicks(h.getLevel()); }

    @GameTest(structure = ARENA, maxTicks = 100)
    public void chargedStrikeHitsAndChains(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 0.5);
        Pig first = pig(h, 5, 7), second = pig(h, 8, 8);
        float a = first.getHealth(), b = second.getHealth();
        check(h, FireBending.lightningCharge(p), "charge starts");
        check(h, (BendingAttachments.fireState(p) & FireBending.LIGHTNING) != 0, "charging is synced");
        h.runAfterDelay(charge(h) + 2, () -> {
            check(h, FireBending.lightningStrike(p, InteractionHand.MAIN_HAND, p.getEyePosition(), at(p, first)), "strike");
            check(h, first.getHealth() < a - 8 || first.isDeadOrDying(), "first pig badly hurt (" + first.getHealth() + ")");
            check(h, second.getHealth() < b, "lightning jumped to the second pig (" + second.getHealth() + ")");
            check(h, !h.getLevel().getEntities(ModEntities.LIGHTNING_ARC, new AABB(p.blockPosition()).inflate(16), e -> true).isEmpty(), "bolt visible");
            check(h, !FireBending.lightningCharging(p), "charge used up");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA)
    public void strikeBeforeChargedFizzles(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 0.5);
        Pig pig = pig(h, 5, 6);
        float start = pig.getHealth();
        FireBending.lightningCharge(p);
        h.runAfterDelay(5, () -> {
            check(h, !FireBending.lightningStrike(p, InteractionHand.MAIN_HAND, p.getEyePosition(), at(p, pig)), "too early");
            check(h, pig.getHealth() == start, "pig unharmed");
            check(h, FireBending.lightningCharge(p), "an early fizzle has no cooldown");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA)
    public void strikeWithoutChargeDoesNothing(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 0.5);
        check(h, !FireBending.lightningStrike(p, InteractionHand.MAIN_HAND, p.getEyePosition(), new Vec3(0, 0, 1)), "no charge, no bolt");
        h.succeed();
    }

    @GameTest(structure = ARENA)
    public void onlyFirebendersMakeLightning(GameTestHelper h) {
        floor(h);
        check(h, !FireBending.lightningCharge(bender(h, Element.AIR, 3.5, 3.5)), "airbender can't");
        check(h, !FireBending.lightningCharge(bender(h, null, 4.5, 3.5)), "non-bender can't");
        h.succeed();
    }

    @GameTest(structure = ARENA, maxTicks = 100)
    public void strikeHasCooldown(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 0.5);
        FireBending.lightningCharge(p);
        h.runAfterDelay(charge(h) + 2, () -> {
            FireBending.lightningStrike(p, InteractionHand.MAIN_HAND, p.getEyePosition(), new Vec3(0, 0, 1));
            check(h, !FireBending.lightningCharge(p), "cooldown after a strike");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA, maxTicks = 300)
    public void holdingTooLongOverloads(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 5.5);
        FireBending.lightningCharge(p);
        h.runAfterDelay(charge(h) + 115, () -> {
            check(h, !FireBending.lightningCharging(p), "the charge got away (overload)");
            check(h, !FireBending.lightningCharge(p), "overload puts lightning on cooldown");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA, maxTicks = 100)
    public void waterConducts(GameTestHelper h) {
        floor(h);
        for (int x = 3; x < 10; x++) for (int z = 5; z < 11; z++) h.setBlock(x, 1, z, Blocks.WATER);
        ServerPlayer p = bender(h, Element.FIRE, 6.5, 1.5);
        Pig target = pig(h, 6, 8), wet = pig(h, 3, 10);
        float wetStart = wet.getHealth();
        FireBending.lightningCharge(p);
        h.runAfterDelay(charge(h) + 2, () -> {
            FireBending.lightningStrike(p, InteractionHand.MAIN_HAND, p.getEyePosition(), at(p, target));
            check(h, wet.getHealth() < wetStart, "pig in the same water got shocked (" + wet.getHealth() + ")");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA)
    public void noLightningUnderwater(GameTestHelper h) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) {
            h.setBlock(x, 1, z, Blocks.STONE);
            for (int y = 2; y < 6; y++) h.setBlock(x, y, z, Blocks.WATER);
        }
        ServerPlayer p = bender(h, Element.FIRE, 2.5, 2.5);
        check(h, !FireBending.lightningCharge(p), "can't gather lightning underwater");
        h.succeed();
    }
}
