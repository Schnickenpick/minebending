package dev.minebending.gametest;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireBending;
import dev.minebending.fire.FireballEntity;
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

/** Firebending on a real (headless) server. Floor at relative y=1, players stand at y=2. */
public class FireGameTests {
    private static void floor(GameTestHelper h) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 1, z, Blocks.STONE);
    }

    private static ServerPlayer bender(GameTestHelper h, Element element, double x, double z) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(x, 2, z)));
        if (element != null) p.setAttached(BendingAttachments.ELEMENT, element);
        return p;
    }

    /** Point the player's view (desktop aim) at a world position. */
    private static void lookAt(ServerPlayer p, Vec3 target) {
        Vec3 d = target.subtract(p.getEyePosition());
        p.setYRot((float) (Math.toDegrees(Math.atan2(-d.x, d.z))));
        p.setXRot((float) (Math.toDegrees(-Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)))));
        p.setYHeadRot(p.getYRot());
    }

    private static Pig pig(GameTestHelper h, int x, int z, boolean ai) {
        Pig pig = h.spawn(EntityTypes.PIG, new BlockPos(x, 2, z));
        pig.setNoAi(!ai);
        return pig;
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) throw h.assertionException(Component.literal(message));
    }

    private static Vec3 aimAt(ServerPlayer p, Pig pig) {
        return pig.position().add(0, pig.getBbHeight() / 2, 0).subtract(p.getEyePosition()).normalize();
    }

    // ------------------------------------------------------------------------------------------------ BLAST
    @GameTest(maxTicks = 60)
    public void blastHitsAndIgnites(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 4.5, 0.5);
        Pig pig = pig(h, 4, 6, false);
        float start = pig.getHealth();
        check(h, FireBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), aimAt(p, pig)), "blast should fire");
        check(h, !h.getLevel().getEntities(ModEntities.FIREBALL, new AABB(p.blockPosition()).inflate(4), e -> true).isEmpty(), "fireball spawned");
        h.succeedWhen(() -> {
            check(h, pig.getHealth() < start, "pig hurt (health " + pig.getHealth() + ")");
            check(h, pig.isOnFire(), "pig burning");
        });
    }

    @GameTest(maxTicks = 80)
    public void blastNeverSetsBlocksOnFire(GameTestHelper h) {
        floor(h);
        for (int x = 0; x < 9; x++) for (int y = 2; y < 6; y++) h.setBlock(x, y, 7, Blocks.OAK_PLANKS);
        ServerPlayer p = bender(h, Element.FIRE, 4.5, 1.5);
        Vec3 wall = h.absoluteVec(new Vec3(4.5, 3, 7));
        FireBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), wall.subtract(p.getEyePosition()).normalize());
        h.runAfterDelay(60, () -> {
            for (int x = 0; x < 9; x++) for (int y = 2; y < 7; y++) for (int z = 0; z < 9; z++)
                check(h, !h.getBlockState(new BlockPos(x, y, z)).is(Blocks.FIRE), "fire block at " + x + "," + y + "," + z);
            h.assertBlockPresent(Blocks.OAK_PLANKS, new BlockPos(4, 3, 7));
            check(h, h.getLevel().getEntities(ModEntities.FIREBALL, new AABB(p.blockPosition()).inflate(12), e -> true).isEmpty(), "fireball gone");
            h.succeed();
        });
    }

    @GameTest
    public void onlyFirebendersBlast(GameTestHelper h) {
        floor(h);
        ServerPlayer earth = bender(h, Element.EARTH, 2.5, 2.5);
        ServerPlayer none = bender(h, null, 3.5, 2.5);
        check(h, !FireBending.blast(earth, InteractionHand.MAIN_HAND, earth.getEyePosition(), new Vec3(0, 0, 1)), "earthbender can't");
        check(h, !FireBending.blast(none, InteractionHand.MAIN_HAND, none.getEyePosition(), new Vec3(0, 0, 1)), "non-bender can't");
        h.succeed();
    }

    @GameTest
    public void blastCooldownIsPerHand(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 4.5, 1.5);
        Vec3 fwd = new Vec3(0, 0, 1);
        check(h, FireBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), fwd), "first blast");
        check(h, !FireBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), fwd), "same hand again: cooldown");
        check(h, FireBending.blast(p, InteractionHand.OFF_HAND, p.getEyePosition(), fwd), "other hand: ok");
        h.succeed();
    }

    @GameTest
    public void blastFizzlesUnderwater(GameTestHelper h) {
        for (int x = 0; x < 5; x++) for (int z = 0; z < 5; z++) {
            h.setBlock(x, 1, z, Blocks.STONE);
            for (int y = 2; y < 6; y++) h.setBlock(x, y, z, Blocks.WATER);
        }
        ServerPlayer p = bender(h, Element.FIRE, 2.5, 2.5);
        h.runAfterDelay(2, () -> {
            check(h, FireBending.underwater(p), "player should be underwater");
            check(h, !FireBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), new Vec3(0, 0, 1)), "no fire underwater");
            h.succeed();
        });
    }

    // ----------------------------------------------------------------------------------------- FLAMETHROWER
    @GameTest(maxTicks = 60)
    public void flamethrowerBurnsWhatsInFront(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 4.5, 1.5);
        Pig front = pig(h, 4, 5, false);
        Pig behind = pig(h, 4, 0, false);
        lookAt(p, front.position().add(0, 0.5, 0));
        check(h, FireBending.flameStart(p, InteractionHand.MAIN_HAND), "flame starts");
        check(h, (BendingAttachments.fireState(p) & FireBending.FLAME_MAIN) != 0, "state synced");
        h.succeedWhen(() -> {
            check(h, front.isOnFire(), "pig in front burns");
            check(h, !behind.isOnFire(), "pig behind is safe");
        });
    }

    @GameTest(maxTicks = 200)
    public void flamethrowerOverheats(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 4.5, 1.5);
        FireBending.flameStart(p, InteractionHand.MAIN_HAND);
        h.runAfterDelay(FireBending.FLAME_MAX_HEAT + 5, () -> {
            check(h, BendingAttachments.fireState(p) == 0, "flame should have stopped (overheat)");
            check(h, !FireBending.flameStart(p, InteractionHand.MAIN_HAND), "can't restart while overheated");
            h.runAfterDelay(FireBending.OVERHEAT_TICKS + 2, () -> {
                check(h, FireBending.flameStart(p, InteractionHand.MAIN_HAND), "cooled down: works again");
                FireBending.flameStop(p);
                h.succeed();
            });
        });
    }

    // ------------------------------------------------------------------------------------------------- JETS
    @GameTest(maxTicks = 120)
    public void jetsRunOutOfFuel(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.setAttached(BendingAttachments.ELEMENT, Element.FIRE);
        p.snapTo(h.absoluteVec(new Vec3(2.5, 8, 2.5)));
        p.getAbilities().flying = true;            // hover in place so it never lands (and refuels)
        p.setOnGround(false);
        check(h, FireBending.jetsStart(p), "jets start");
        h.runAfterDelay(FireBending.JET_FUEL + 3, () -> {
            check(h, (BendingAttachments.fireState(p) & FireBending.JETS) == 0, "jets should be out of fuel");
            check(h, !FireBending.jetsStart(p), "no restart in the air without fuel");
            h.succeed();
        });
    }

    // ------------------------------------------------------------------------------------------------- NOVA
    @GameTest(maxTicks = 60)
    public void novaBlastsEverythingAway(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.FIRE, 4.5, 4.5);
        Pig[] pigs = {pig(h, 7, 4, true), pig(h, 1, 4, true), pig(h, 4, 7, true)};   // far enough to survive the hit
        Vec3 center = p.position();
        double[] startDist = new double[3];
        for (int i = 0; i < 3; i++) startDist[i] = pigs[i].position().distanceTo(center);
        h.runAfterDelay(2, () -> check(h, FireBending.nova(p), "nova fires"));
        h.runAfterDelay(3, () -> check(h, !FireBending.nova(p), "nova cooldown"));
        h.succeedWhen(() -> {
            for (int i = 0; i < 3; i++) {
                check(h, pigs[i].isOnFire(), "pig " + i + " burning");
                double d = pigs[i].position().distanceTo(center);
                check(h, d > startDist[i] + 1.5, "pig " + i + " pushed away (" + startDist[i] + " -> " + d + ")");
            }
        });
    }
}
