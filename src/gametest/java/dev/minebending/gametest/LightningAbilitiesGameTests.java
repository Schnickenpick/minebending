package dev.minebending.gametest;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireBending;
import dev.minebending.fire.LightningAbilities;
import dev.minebending.registry.ModEntities;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Advanced lightning: redirection, call down (storm), burst. Mock players are creative, so they never take damage
 * themselves; whether a bolt was caught shows in where it went next (pigs) and in the stance being used up.
 */
public class LightningAbilitiesGameTests {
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

    private static Vec3 mid(LivingEntity e) { return e.position().add(0, e.getBbHeight() / 2, 0); }

    private static Vec3 at(ServerPlayer p, LivingEntity target) { return mid(target).subtract(p.getEyePosition()).normalize(); }

    private static boolean hurt(Pig pig, float start) { return pig.getHealth() < start || pig.isDeadOrDying(); }

    private static int charge(GameTestHelper h) { return FireBending.lightningChargeTicks(h.getLevel()); }

    // ------------------------------------------------------------------------------------------- redirection
    @GameTest(structure = ARENA, maxTicks = 100)
    public void redirectSendsTheBoltOnward(GameTestHelper h) {
        floor(h);
        ServerPlayer attacker = bender(h, Element.FIRE, 5.5, 0.5);
        ServerPlayer iroh = bender(h, Element.FIRE, 5.5, 9.5);
        Pig nearAttacker = pig(h, 2, 1), nearIroh = pig(h, 8, 8);
        float a = nearAttacker.getHealth(), b = nearIroh.getHealth();
        iroh.lookAt(EntityAnchorArgument.Anchor.EYES, attacker.getEyePosition());     // catching hand towards the bolt
        check(h, LightningAbilities.redirectStart(iroh, InteractionHand.MAIN_HAND), "stance starts");
        check(h, FireBending.lightningCharge(attacker), "attacker charges");
        h.runAfterDelay(charge(h) + 2, () -> {
            check(h, FireBending.lightningStrike(attacker, InteractionHand.MAIN_HAND, attacker.getEyePosition(), at(attacker, iroh)), "strike");
            check(h, !LightningAbilities.inRedirectStance(iroh), "the stance caught the bolt (used up); iroh hp " + iroh.getHealth() + " look " + iroh.getLookAngle() + " pigs " + nearAttacker.getHealth() + "/" + nearIroh.getHealth());
            check(h, hurt(nearAttacker, a), "redirected bolt came back and jumped to the pig by the attacker (" + nearAttacker.getHealth() + ")");
            check(h, nearIroh.getHealth() == b, "nothing jumped off the redirecting bender (" + nearIroh.getHealth() + ")");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA, maxTicks = 100)
    public void redirectFacingAwayTakesTheHit(GameTestHelper h) {
        floor(h);
        ServerPlayer attacker = bender(h, Element.FIRE, 5.5, 0.5);
        ServerPlayer iroh = bender(h, Element.FIRE, 5.5, 9.5);
        Pig nearAttacker = pig(h, 2, 1), nearIroh = pig(h, 8, 8);
        float a = nearAttacker.getHealth(), b = nearIroh.getHealth();
        iroh.lookAt(EntityAnchorArgument.Anchor.EYES, iroh.getEyePosition().add(attacker.getEyePosition().subtract(iroh.getEyePosition()).scale(-1)));
        check(h, LightningAbilities.redirectStart(iroh, InteractionHand.MAIN_HAND), "stance starts");
        FireBending.lightningCharge(attacker);
        h.runAfterDelay(charge(h) + 2, () -> {
            check(h, FireBending.lightningStrike(attacker, InteractionHand.MAIN_HAND, attacker.getEyePosition(), at(attacker, iroh)), "strike");
            check(h, LightningAbilities.inRedirectStance(iroh), "back turned: nothing caught, stance still there");
            check(h, hurt(nearIroh, b), "bolt hit the bender normally and jumped on (" + nearIroh.getHealth() + ")");
            check(h, nearAttacker.getHealth() == a, "nothing came back (" + nearAttacker.getHealth() + ")");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA, maxTicks = 120)
    public void redirectStanceLapses(GameTestHelper h) {
        floor(h);
        ServerPlayer iroh = bender(h, Element.FIRE, 5.5, 5.5);
        check(h, LightningAbilities.redirectStart(iroh, InteractionHand.MAIN_HAND), "stance starts");
        check(h, LightningAbilities.inRedirectStance(iroh), "in stance");
        h.runAfterDelay(LightningAbilities.REDIRECT_WINDOW + 5, () -> {
            check(h, !LightningAbilities.inRedirectStance(iroh), "can't hold the channel open forever");
            LightningAbilities.redirectStop(iroh);
            check(h, !LightningAbilities.redirectStart(iroh, InteractionHand.MAIN_HAND), "short rest before the next stance");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA)
    public void redirectRules(GameTestHelper h) {
        floor(h);
        check(h, !LightningAbilities.redirectStart(bender(h, Element.AIR, 2.5, 2.5), InteractionHand.MAIN_HAND), "airbenders can't");
        ServerPlayer charging = bender(h, Element.FIRE, 7.5, 7.5);
        FireBending.lightningCharge(charging);
        check(h, !LightningAbilities.redirectStart(charging, InteractionHand.MAIN_HAND), "not while making your own lightning");
        ServerPlayer iroh = bender(h, Element.FIRE, 4.5, 7.5);
        check(h, LightningAbilities.redirectStart(iroh, InteractionHand.OFF_HAND), "stance");
        FireBending.lightningCharge(iroh);
        check(h, !LightningAbilities.inRedirectStance(iroh), "starting a charge leaves the stance");
        h.succeed();
    }

    // --------------------------------------------------------------------------------------------- call down
    @GameTest(structure = ARENA, maxTicks = 100)
    public void callDownInAStormHitsTheArea(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 0.5);
        LightningAbilities.TEST_STORM.add(p.getUUID());
        Pig target = pig(h, 5, 8), beside = pig(h, 7, 9), far = pig(h, 1, 2);
        float t = target.getHealth(), b = beside.getHealth(), f = far.getHealth();
        FireBending.lightningCharge(p);
        h.runAfterDelay(charge(h) + 2, () -> {
            boolean ok = LightningAbilities.callDown(p, InteractionHand.MAIN_HAND, p.getEyePosition(), at(p, target));
            LightningAbilities.TEST_STORM.remove(p.getUUID());
            check(h, ok, "call down");
            check(h, hurt(target, t), "target hit (" + target.getHealth() + ")");
            check(h, hurt(beside, b), "area damage (" + beside.getHealth() + ")");
            check(h, far.getHealth() == f, "far pig untouched (" + far.getHealth() + ")");
            check(h, !FireBending.lightningCharging(p), "charge used up");
            check(h, !h.getLevel().getEntities(ModEntities.LIGHTNING_ARC, new AABB(target.blockPosition()).inflate(4, 40, 4), e -> e.getY() > target.getY() + 10).isEmpty(),
                    "bolt comes from high above");
            check(h, !FireBending.lightningCharge(p), "cooldown");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA, maxTicks = 100)
    public void callDownNeedsAStorm(GameTestHelper h) {
        floor(h);
        if (h.getLevel().isThundering()) {         // the test world happens to be stormy: nothing to check here
            h.succeed();
            return;
        }
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 0.5);
        Pig target = pig(h, 5, 8);
        float t = target.getHealth();
        FireBending.lightningCharge(p);
        h.runAfterDelay(charge(h) + 2, () -> {
            check(h, !LightningAbilities.callDown(p, InteractionHand.MAIN_HAND, p.getEyePosition(), at(p, target)), "no storm, no bolt from the sky");
            check(h, target.getHealth() == t, "pig unharmed (" + target.getHealth() + " by " + target.getLastDamageSource() + " at " + target.position() + ")");
            check(h, !FireBending.lightningCharging(p), "the charge fizzled away");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA)
    public void callDownBeforeChargedFizzles(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 0.5);
        LightningAbilities.TEST_STORM.add(p.getUUID());
        Pig target = pig(h, 5, 8);
        float t = target.getHealth();
        FireBending.lightningCharge(p);
        h.runAfterDelay(4, () -> {
            boolean ok = LightningAbilities.callDown(p, InteractionHand.MAIN_HAND, p.getEyePosition(), at(p, target));
            LightningAbilities.TEST_STORM.remove(p.getUUID());
            check(h, !ok, "too early");
            check(h, target.getHealth() == t, "pig unharmed (" + target.getHealth() + " by " + target.getLastDamageSource() + " at " + target.position() + ")");
            h.succeed();
        });
    }

    // ------------------------------------------------------------------------------------------------- burst
    @GameTest(structure = ARENA, maxTicks = 100)
    public void burstShocksEverythingAround(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 5.5);
        Pig a = pig(h, 5, 3), b = pig(h, 8, 7), far = pig(h, 0, 10);
        float sa = a.getHealth(), sb = b.getHealth(), sf = far.getHealth();
        FireBending.lightningCharge(p);
        h.runAfterDelay(charge(h) + 2, () -> {
            check(h, LightningAbilities.burst(p), "burst");
            check(h, hurt(a, sa) && hurt(b, sb), "both nearby pigs shocked (" + a.getHealth() + ", " + b.getHealth() + ")");
            check(h, a.getHealth() > sa - LightningAbilities.BURST_DAMAGE - 0.01f, "weaker than a strike");
            check(h, far.getHealth() == sf, "out of reach (" + far.getHealth() + ")");
            check(h, !FireBending.lightningCharging(p), "charge used up");
            check(h, !FireBending.lightningCharge(p), "cooldown");
            h.succeed();
        });
    }

    @GameTest(structure = ARENA)
    public void burstNeedsAFullCharge(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 5.5, 5.5);
        Pig a = pig(h, 5, 3);
        float sa = a.getHealth();
        check(h, !LightningAbilities.burst(p), "no charge, no burst");
        FireBending.lightningCharge(p);
        h.runAfterDelay(4, () -> {
            check(h, !LightningAbilities.burst(p), "too early");
            check(h, a.getHealth() == sa, "pig unharmed");
            h.succeed();
        });
    }
}
