package dev.minebending.gametest;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireBending;
import dev.minebending.registry.ModEntities;
import dev.minebending.water.WaterBending;
import dev.minebending.water.WaterOrbEntity;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Waterbending on a real (headless) server. Stone floor at relative y=1, players stand at y=2. A "basin" is a water
 * source at y=2 surrounded by stone so it doesn't spread.
 */
public class WaterGameTests {
    private static void floor(GameTestHelper h) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 1, z, Blocks.STONE);
    }

    /** Roof at y=6 so rain (if the test world has weather) can't be a water source. */
    private static void roof(GameTestHelper h) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 6, z, Blocks.STONE);
    }

    /** One water source at (x, 2, z) with a stone rim. */
    private static void basin(GameTestHelper h, int x, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) h.setBlock(x + dx, 2, z + dz, Blocks.STONE);
        h.setBlock(x, 2, z, Blocks.WATER);
    }

    private static ServerPlayer bender(GameTestHelper h, Element element, double x, double z) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(x, 2, z)));
        if (element != null) p.setAttached(BendingAttachments.ELEMENT, element);
        return p;
    }

    private static Pig pig(GameTestHelper h, int x, int z, boolean ai) {
        Pig pig = h.spawn(EntityTypes.PIG, new BlockPos(x, 2, z));
        pig.setNoAi(!ai);
        return pig;
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) throw h.assertionException(Component.literal(message));
    }

    private static final Vec3 DOWN = new Vec3(0, -1, 0);

    /**
     * Point a "hand" 1.5 blocks above a relative block straight down onto it (the player must stand within ~2 blocks:
     * the server ignores aim origins > 3 blocks from the eyes).
     */
    private static boolean drawFrom(GameTestHelper h, ServerPlayer p, BlockPos rel) {
        return WaterBending.draw(p, InteractionHand.MAIN_HAND, h.absoluteVec(Vec3.atCenterOf(rel).add(0, 1.5, 0)), DOWN);
    }

    private static List<WaterOrbEntity> orbs(GameTestHelper h) {
        AABB area = new AABB(Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(-1, 0, -1))), Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(10, 10, 10))));
        return h.getLevel().getEntities(ModEntities.WATER_ORB, area, e -> true);
    }

    // ------------------------------------------------------------------------------------------------- DRAW
    @GameTest
    public void drawNeedsWater(GameTestHelper h) {
        floor(h);
        roof(h);
        ServerPlayer p = bender(h, Element.WATER, 3.5, 4.5);
        BlockPos dry = new BlockPos(4, 1, 4);
        check(h, !drawFrom(h, p, dry), "no water: no draw");
        check(h, orbs(h).isEmpty(), "no orb without water");

        BlockPos water = new BlockPos(5, 2, 4);
        basin(h, 5, 4);
        check(h, drawFrom(h, p, water), "draw from the basin");
        check(h, orbs(h).size() == 1, "one orb, got " + orbs(h).size());
        h.assertBlockPresent(Blocks.WATER, water);          // drawing never removes the source
        check(h, !drawFrom(h, p, water), "main hand is full");
        h.succeed();
    }

    @GameTest(maxTicks = 100)
    public void orbFloatsToHand(GameTestHelper h) {
        floor(h);
        basin(h, 5, 4);
        ServerPlayer p = bender(h, Element.WATER, 3.5, 4.5);
        drawFrom(h, p, new BlockPos(5, 2, 4));
        h.runAfterDelay(20, () -> {
            WaterOrbEntity orb = orbs(h).get(0);
            Vec3 want = WaterOrbEntity.holdTarget(p, InteractionHand.MAIN_HAND);
            double dist = orb.position().add(0, orb.getBbHeight() / 2, 0).distanceTo(want);
            check(h, orb.isHeld(), "still held");
            check(h, dist < 0.5, "orb should float at the hand, distance " + dist);
            h.succeed();
        });
    }

    // ------------------------------------------------------------------------------------------------ THROW
    @GameTest(maxTicks = 100)
    public void thrownOrbHurtsMob(GameTestHelper h) {
        floor(h);
        basin(h, 1, 1);
        ServerPlayer p = bender(h, Element.WATER, 3.5, 1.5);
        Pig pig = pig(h, 4, 7, false);
        float start = pig.getHealth();
        drawFrom(h, p, new BlockPos(1, 2, 1));
        h.runAfterDelay(15, () -> {
            WaterOrbEntity orb = orbs(h).get(0);
            Vec3 to = pig.position().add(0, 0.5, 0).subtract(orb.position().add(0, 0.25, 0)).normalize();
            check(h, WaterBending.throwOrb(p, InteractionHand.MAIN_HAND, to.scale(8.0)), "throw");
        });
        h.succeedWhen(() -> {
            check(h, pig.getHealth() < start, "pig hurt (health " + pig.getHealth() + ")");
            check(h, orbs(h).isEmpty(), "orb splashed");
        });
    }

    @GameTest(maxTicks = 100)
    public void thrownOrbExtinguishesBurningMob(GameTestHelper h) {
        floor(h);
        basin(h, 1, 1);
        ServerPlayer p = bender(h, Element.WATER, 3.5, 1.5);
        Pig pig = pig(h, 4, 7, false);
        pig.igniteForSeconds(30);
        drawFrom(h, p, new BlockPos(1, 2, 1));
        h.runAfterDelay(15, () -> {
            check(h, pig.isOnFire(), "pig should still be burning before the throw");
            WaterOrbEntity orb = orbs(h).get(0);
            Vec3 to = pig.position().add(0, 0.5, 0).subtract(orb.position().add(0, 0.25, 0)).normalize();
            WaterBending.throwOrb(p, InteractionHand.MAIN_HAND, to.scale(8.0));
        });
        h.succeedWhen(() -> {                                 // the orb exists from the start, so this waits for the hit
            check(h, orbs(h).isEmpty(), "orb splashed");
            check(h, !pig.isOnFire(), "pig put out");
        });
    }

    // ----------------------------------------------------------------------------------------------- FREEZE
    @GameTest(maxTicks = WaterBending.ICE_TICKS + 60)
    public void frozenWaterRevertsToWater(GameTestHelper h) {
        floor(h);
        // a pool filling the area (stone rim), with a stone platform for the player at (2, 2, 4)
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) {
            boolean rim = x == 0 || z == 0 || x == 8 || z == 8 || (x == 2 && z == 4);
            h.setBlock(x, 2, z, rim ? Blocks.STONE : Blocks.WATER);
        }
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(2.5, 3, 4.5)));
        p.setAttached(BendingAttachments.ELEMENT, Element.WATER);
        BlockPos near = new BlockPos(4, 2, 4), far = new BlockPos(7, 2, 7);
        check(h, WaterBending.freeze(p), "freeze");
        h.assertBlockPresent(Blocks.ICE, near);
        h.assertBlockPresent(Blocks.WATER, far);           // outside the radius
        h.assertBlockPresent(Blocks.STONE, new BlockPos(2, 2, 4));
        check(h, !WaterBending.freeze(p), "freeze cooldown");
        h.runAfterDelay(WaterBending.ICE_TICKS + 5, () -> {
            for (int x = 1; x < 8; x++) for (int z = 1; z < 8; z++) {
                if (x == 2 && z == 4) continue;
                h.assertBlockPresent(Blocks.WATER, new BlockPos(x, 2, z));
            }
            h.succeed();
        });
    }

    @GameTest(maxTicks = WaterBending.CAGE_TICKS + 40)
    public void freezeSlowsAndCagesMobThenMelts(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.WATER, 4.5, 3.5);
        Pig pig = pig(h, 4, 6, false);
        pig.igniteForSeconds(30);
        BlockPos[] cage = {new BlockPos(4, 2, 5), new BlockPos(4, 2, 7), new BlockPos(3, 2, 6), new BlockPos(5, 2, 6)};
        h.runAfterDelay(2, () -> {
            check(h, WaterBending.freeze(p), "freeze");
            check(h, pig.hasEffect(MobEffects.SLOWNESS), "pig slowed");
            check(h, !pig.isOnFire(), "fire put out");
            for (BlockPos c : cage) h.assertBlockPresent(Blocks.PACKED_ICE, c);
        });
        h.runAfterDelay(WaterBending.CAGE_TICKS + 10, () -> {
            for (BlockPos c : cage) h.assertBlockPresent(Blocks.AIR, c);
            h.succeed();
        });
    }

    @GameTest
    public void breakingTempIceRestoresOriginalWithoutDrops(GameTestHelper h) {
        floor(h);
        basin(h, 6, 4);
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(5.5, 3, 3.5)));      // standing on the basin rim
        p.setAttached(BendingAttachments.ELEMENT, Element.WATER);
        BlockPos water = new BlockPos(6, 2, 4);
        check(h, WaterBending.freeze(p), "freeze");
        h.assertBlockPresent(Blocks.ICE, water);
        p.gameMode.destroyBlock(h.absolutePos(water));
        h.assertBlockPresent(Blocks.WATER, water);
        h.assertItemEntityNotPresent(net.minecraft.world.item.Items.ICE);
        h.succeed();
    }

    // ------------------------------------------------------------------------------------------------- WAVE
    @GameTest(maxTicks = 80)
    public void wavePushesMobsAway(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.WATER, 4.5, 0.5);
        Pig[] pigs = {pig(h, 4, 3, true), pig(h, 3, 3, true), pig(h, 5, 3, true)};
        double[] startZ = new double[3];
        boolean[] fired = {false};
        h.runAfterDelay(2, () -> {
            for (int i = 0; i < 3; i++) startZ[i] = pigs[i].getZ();
            check(h, WaterBending.wave(p, new Vec3(0, 0, 1)), "wave");
            check(h, !WaterBending.wave(p, new Vec3(0, 0, 1)), "wave cooldown");
            fired[0] = true;
        });
        h.succeedWhen(() -> {
            check(h, fired[0], "wave not fired yet");
            for (int i = 0; i < 3; i++) {
                double dz = pigs[i].getZ() - startZ[i];
                check(h, dz > 1.5, "pig " + i + " washed away (dz " + dz + ")");
            }
        });
    }

    // ----------------------------------------------------------------------------------------------- SHIELD
    @GameTest(maxTicks = 60)
    public void shieldDousesFireBlast(GameTestHelper h) {
        floor(h);
        ServerPlayer water = bender(h, Element.WATER, 4.5, 6.5);
        ServerPlayer fire = bender(h, Element.FIRE, 4.5, 0.5);
        float start = water.getHealth();
        check(h, WaterBending.shieldStart(water), "shield up");
        check(h, (BendingAttachments.waterState(water) & WaterBending.SHIELD) != 0, "state synced");
        Vec3 dir = water.position().add(0, 1, 0).subtract(fire.getEyePosition()).normalize();
        check(h, FireBending.blast(fire, InteractionHand.MAIN_HAND, fire.getEyePosition(), dir), "blast fired");
        h.runAfterDelay(20, () -> {
            check(h, h.getLevel().getEntities(ModEntities.FIREBALL, new AABB(water.blockPosition()).inflate(10), e -> true).isEmpty(), "fireball doused");
            check(h, water.getHealth() >= start, "waterbender unhurt (" + water.getHealth() + ")");
            check(h, !water.isOnFire(), "waterbender not burning");
            WaterBending.shieldStop(water);
            h.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void shieldRunsOutOfStamina(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.WATER, 4.5, 4.5);
        check(h, WaterBending.shieldStart(p), "shield up");
        h.runAfterDelay(WaterBending.SHIELD_MAX + 5, () -> {
            check(h, BendingAttachments.waterState(p) == 0, "shield should have collapsed (stamina)");
            check(h, !WaterBending.shieldStart(p), "can't restart while exhausted");
            h.runAfterDelay(WaterBending.SHIELD_EXHAUSTED_TICKS + 2, () -> {
                check(h, WaterBending.shieldStart(p), "rested: works again");
                WaterBending.shieldStop(p);
                h.succeed();
            });
        });
    }

    // ------------------------------------------------------------------------------------------------- misc
    @GameTest
    public void onlyWaterbendersBend(GameTestHelper h) {
        floor(h);
        basin(h, 5, 4);
        ServerPlayer earth = bender(h, Element.EARTH, 2.5, 3.5);
        ServerPlayer none = bender(h, null, 2.5, 5.5);
        for (ServerPlayer p : new ServerPlayer[] {earth, none}) {
            check(h, !drawFrom(h, p, new BlockPos(5, 2, 4)), "no draw");
            check(h, !WaterBending.freeze(p), "no freeze");
            check(h, !WaterBending.wave(p, new Vec3(0, 0, 1)), "no wave");
            check(h, !WaterBending.shieldStart(p), "no shield");
        }
        h.assertBlockPresent(Blocks.WATER, new BlockPos(5, 2, 4));
        check(h, orbs(h).isEmpty(), "no orbs");
        h.succeed();
    }
}
