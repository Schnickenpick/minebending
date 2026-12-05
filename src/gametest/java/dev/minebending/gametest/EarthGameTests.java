package dev.minebending.gametest;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.earth.BentBlockEntity;
import dev.minebending.earth.EarthBending;
import dev.minebending.registry.ModEntities;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Earthbending on a real (headless) server. Each test builds a small dirt floor at relative y=1 and uses a mock
 * player standing on it at y=2. Aim origins/directions are what a VR hand or desktop eye would send.
 */
public class EarthGameTests {
    private static final Vec3 DOWN = new Vec3(0, -1, 0);

    private static void floor(GameTestHelper h, Block block) {
        for (int x = 0; x < 7; x++) for (int z = 0; z < 7; z++) h.setBlock(x, 1, z, block);
    }

    /** Players must stand near what they aim at: the server ignores aim origins > 3 blocks from the eyes. */
    private static ServerPlayer bender(GameTestHelper h, Element element, double x, double z) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(x, 2, z)));
        if (element != null) p.setAttached(BendingAttachments.ELEMENT, element);
        return p;
    }

    /** Aim from 1.5 blocks above a relative block straight down onto it (like pointing a hand at the ground). */
    private static Vec3 above(GameTestHelper h, BlockPos rel) {
        return h.absoluteVec(Vec3.atCenterOf(rel).add(0, 1.5, 0));
    }

    private static List<BentBlockEntity> bentBlocks(GameTestHelper h) {
        // only this test's own area: tests run side by side
        AABB area = new AABB(Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(-1, 0, -1))), Vec3.atLowerCornerOf(h.absolutePos(new BlockPos(8, 10, 8))));
        return h.getLevel().getEntities(ModEntities.BENT_BLOCK, area, e -> true);
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) throw h.assertionException(Component.literal(message));
    }

    // ------------------------------------------------------------------------------------------------ LIFT
    @GameTest
    public void liftRipsBlockOutOfGround(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        ServerPlayer p = bender(h, Element.EARTH, 2.5, 2.5);
        BlockPos target = new BlockPos(3, 1, 3);
        check(h, EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, target), DOWN), "lift should succeed");
        h.assertBlockPresent(Blocks.AIR, target);
        check(h, bentBlocks(h).size() == 1, "one bent block expected, got " + bentBlocks(h).size());
        check(h, bentBlocks(h).get(0).getBlockState().is(Blocks.DIRT), "bent block should be dirt");
        h.succeed();
    }

    @GameTest(maxTicks = 100)
    public void liftedBlockFloatsToHand(GameTestHelper h) {
        floor(h, Blocks.STONE);
        ServerPlayer p = bender(h, Element.EARTH, 3.5, 3.5);
        BlockPos target = new BlockPos(4, 1, 4);
        EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, target), DOWN);
        h.runAfterDelay(20, () -> {
            BentBlockEntity b = bentBlocks(h).get(0);
            Vec3 want = BentBlockEntity.holdTarget(p, InteractionHand.MAIN_HAND);
            double dist = b.position().add(0, 0.5, 0).distanceTo(want);
            check(h, b.isHeld(), "still held");
            check(h, dist < 0.5, "block should float at the hand, distance " + dist);
            h.succeed();
        });
    }

    @GameTest
    public void cannotLiftChest(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        BlockPos target = new BlockPos(3, 1, 3);
        h.setBlock(target, Blocks.CHEST);
        ServerPlayer p = bender(h, Element.EARTH, 2.5, 2.5);
        check(h, !EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, target), DOWN), "chest must not be liftable");
        h.assertBlockPresent(Blocks.CHEST, target);
        h.succeed();
    }

    @GameTest
    public void cannotLiftNonEarthBlock(GameTestHelper h) {
        floor(h, Blocks.OAK_PLANKS);
        ServerPlayer p = bender(h, Element.EARTH, 2.5, 2.5);
        check(h, !EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, new BlockPos(3, 1, 3)), DOWN), "planks are not earth");
        h.succeed();
    }

    @GameTest
    public void nonEarthbenderCannotLift(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        ServerPlayer fire = bender(h, Element.FIRE, 2.5, 2.5);
        ServerPlayer none = bender(h, null, 2.5, 3.5);
        BlockPos target = new BlockPos(3, 1, 3);
        check(h, !EarthBending.lift(fire, InteractionHand.MAIN_HAND, above(h, target), DOWN), "firebender can't earthbend");
        check(h, !EarthBending.lift(none, InteractionHand.MAIN_HAND, above(h, target), DOWN), "non-bender can't earthbend");
        h.assertBlockPresent(Blocks.DIRT, target);
        h.succeed();
    }

    @GameTest(maxTicks = 100)
    public void oneBlockPerHand(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        ServerPlayer p = bender(h, Element.EARTH, 3.5, 2.5);
        check(h, EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, new BlockPos(3, 1, 3)), DOWN), "first lift");
        h.runAfterDelay(8, () -> {   // past the lift cooldown
            check(h, !EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, new BlockPos(4, 1, 4)), DOWN), "main hand is full");
            check(h, EarthBending.lift(p, InteractionHand.OFF_HAND, above(h, new BlockPos(4, 1, 4)), DOWN), "off hand is free");
            h.succeed();
        });
    }

    // --------------------------------------------------------------------------------------- THROW / DROP
    @GameTest(maxTicks = 200)
    public void thrownBlockLandsAsBlockAgain(GameTestHelper h) {
        floor(h, Blocks.STONE);
        ServerPlayer p = bender(h, Element.EARTH, 1.5, 1.5);
        BlockPos target = new BlockPos(2, 1, 2);
        EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, target), DOWN);
        h.runAfterDelay(15, () -> EarthBending.throwBlock(p, InteractionHand.MAIN_HAND, new Vec3(0.3, 1.0, 1.5)));  // gentle lob
        h.succeedWhen(() -> {
            check(h, bentBlocks(h).isEmpty(), "block still flying");
            // 49 floor blocks - 1 lifted + 1 landed (on the floor, or back in its own hole) = 49
            int stone = 0;
            for (int x = -1; x < 8; x++) for (int z = -1; z < 8; z++) for (int y = 1; y < 5; y++)
                if (h.getBlockState(new BlockPos(x, y, z)).is(Blocks.STONE)) stone++;
            check(h, stone == 49, "the thrown stone should have landed as a block again (stone count " + stone + ", want 49)");
        });
    }

    @GameTest(maxTicks = 100)
    public void droppedBlockFallsAndLands(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        ServerPlayer p = bender(h, Element.EARTH, 3.5, 3.5);
        EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, new BlockPos(3, 1, 5)), DOWN);
        h.runAfterDelay(15, () -> check(h, EarthBending.drop(p, InteractionHand.MAIN_HAND), "drop should work"));
        h.succeedWhen(() -> check(h, bentBlocks(h).isEmpty(), "block should have landed"));
    }

    @GameTest(maxTicks = 200)
    public void thrownBlockHurtsMob(GameTestHelper h) {
        floor(h, Blocks.STONE);
        for (int x = 0; x < 7; x++) for (int y = 2; y < 6; y++) h.setBlock(x, y, 7, Blocks.GLASS);   // backstop
        ServerPlayer p = bender(h, Element.EARTH, 3.5, 0.5);
        p.setYRot(0);   // facing +z (south)
        Pig pig = h.spawn(EntityTypes.PIG, new BlockPos(3, 2, 5));
        pig.setNoAi(true);
        float startHealth = pig.getHealth();
        EarthBending.lift(p, InteractionHand.MAIN_HAND, above(h, new BlockPos(1, 1, 1)), DOWN);
        h.runAfterDelay(20, () -> {
            BentBlockEntity b = bentBlocks(h).get(0);
            Vec3 toPig = pig.position().add(0, 0.5, 0).subtract(b.position().add(0, 0.5, 0)).normalize();
            EarthBending.throwBlock(p, InteractionHand.MAIN_HAND, toPig.scale(8.0));    // hard punch at the pig
        });
        h.succeedWhen(() -> check(h, pig.getHealth() < startHealth, "pig should be hurt (health " + pig.getHealth() + ")"));
    }

    // ---------------------------------------------------------------------------------------------- PILLAR
    @GameTest(maxTicks = 100)
    public void pillarGrowsThreeBlocks(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        ServerPlayer p = bender(h, Element.EARTH, 3.5, 3.5);
        BlockPos base = new BlockPos(4, 1, 4);
        check(h, EarthBending.pillar(p, InteractionHand.MAIN_HAND, above(h, base), DOWN), "pillar should succeed");
        h.succeedWhen(() -> {
            for (int i = 1; i <= EarthBending.PILLAR_HEIGHT; i++) h.assertBlockPresent(Blocks.DIRT, base.above(i));
            h.assertBlockPresent(Blocks.AIR, base.above(EarthBending.PILLAR_HEIGHT + 1));
        });
    }

    @GameTest(maxTicks = 100)
    public void pillarStopsAtCeiling(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        BlockPos base = new BlockPos(4, 1, 4);
        h.setBlock(base.above(3), Blocks.OAK_PLANKS);     // only 2 free blocks above the base
        ServerPlayer p = bender(h, Element.EARTH, 5.5, 3.5);
        Vec3 origin = h.absoluteVec(Vec3.atCenterOf(base).add(1.4, 1.2, 0));    // aim diagonally under the planks
        Vec3 dir = h.absoluteVec(Vec3.atCenterOf(base).add(0, 0.5, 0)).subtract(origin);
        check(h, EarthBending.pillar(p, InteractionHand.MAIN_HAND, origin, dir), "pillar should succeed");
        h.succeedWhen(() -> {
            h.assertBlockPresent(Blocks.DIRT, base.above(1));
            h.assertBlockPresent(Blocks.DIRT, base.above(2));
            h.assertBlockPresent(Blocks.OAK_PLANKS, base.above(3));
        });
    }

    @GameTest(maxTicks = 100)
    public void pillarLaunchesWhatStandsOnIt(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        BlockPos base = new BlockPos(4, 1, 4);
        // armor stand: has physics but no AI (no-AI mobs ignore velocity, so they'd never get launched)
        ArmorStand stand = h.spawn(EntityTypes.ARMOR_STAND, base.above());
        double startY = stand.getY();
        ServerPlayer p = bender(h, Element.EARTH, 3.5, 4.5);
        // aim straight down through the pig (aim rays ignore entities) onto the block it stands on
        Vec3 origin = h.absoluteVec(Vec3.atCenterOf(base).add(0, 2.5, 0));
        check(h, EarthBending.pillar(p, InteractionHand.MAIN_HAND, origin, DOWN), "pillar should succeed");
        h.succeedWhen(() -> check(h, stand.getY() > startY + 3.2, "stand should be launched above the pillar (dy " + (stand.getY() - startY) + ")"));
    }

    @GameTest
    public void pillarCooldown(GameTestHelper h) {
        floor(h, Blocks.DIRT);
        ServerPlayer p = bender(h, Element.EARTH, 4.5, 3.0);
        check(h, EarthBending.pillar(p, InteractionHand.MAIN_HAND, above(h, new BlockPos(4, 1, 4)), DOWN), "first pillar");
        check(h, !EarthBending.pillar(p, InteractionHand.MAIN_HAND, above(h, new BlockPos(5, 1, 2)), DOWN), "second pillar right away is on cooldown");
        h.succeed();
    }

    // ------------------------------------------------------------------------------------------------ WALL
    @GameTest(maxTicks = 100)
    public void wallRisesInFrontOfPlayer(GameTestHelper h) {
        floor(h, Blocks.STONE);
        ServerPlayer p = bender(h, Element.EARTH, 3.5, 0.5);
        check(h, EarthBending.wall(p, new Vec3(0, -0.2, 1)), "wall should succeed");   // facing +z
        h.succeedWhen(() -> {
            // 2.5 blocks in front of z=0.5 -> z=3, 3 wide around x=3, 2 high on the floor (y=1)
            for (int x = 2; x <= 4; x++) {
                h.assertBlockPresent(Blocks.STONE, new BlockPos(x, 2, 3));
                h.assertBlockPresent(Blocks.STONE, new BlockPos(x, 3, 3));
                h.assertBlockPresent(Blocks.AIR, new BlockPos(x, 4, 3));
            }
            h.assertBlockPresent(Blocks.AIR, new BlockPos(3, 2, 2));
        });
    }
}
