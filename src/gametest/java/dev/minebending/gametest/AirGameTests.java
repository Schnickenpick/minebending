package dev.minebending.gametest;

import dev.minebending.air.AirBending;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.fire.FireballEntity;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Airbending on a real (headless) server. Floor at relative y=1, players stand at y=2. */
public class AirGameTests {
    private static void floor(GameTestHelper h) {
        for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(x, 1, z, Blocks.STONE);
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

    private static Vec3 aimAt(ServerPlayer p, Entity target) {
        return target.position().add(0, target.getBbHeight() / 2, 0).subtract(p.getEyePosition()).normalize();
    }

    private static boolean ownedBy(Arrow arrow, ServerPlayer p) {
        Entity owner = arrow.getOwner();
        return owner != null && owner.getUUID().equals(p.getUUID());
    }

    // ------------------------------------------------------------------------------------------------ BLAST
    @GameTest(maxTicks = 60)
    public void blastPushesPigAway(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 0.5);
        Pig pig = pig(h, 4, 3, true);           // AI on: mobs without AI ignore velocity
        double start = pig.position().distanceTo(p.position());
        float health = pig.getHealth();
        h.runAfterDelay(2, () -> check(h, AirBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), aimAt(p, pig)), "blast fires"));
        h.succeedWhen(() -> {
            double d = pig.position().distanceTo(p.position());
            check(h, d > start + 2, "pig pushed away (" + start + " -> " + d + ")");
            check(h, pig.getHealth() >= health, "blast itself does no damage");
        });
    }

    @GameTest
    public void blastDeflectsFireballAndArrow(GameTestHelper h) {
        floor(h);
        ServerPlayer air = bender(h, Element.AIR, 4.5, 1.5);
        ServerPlayer fire = bender(h, Element.FIRE, 4.5, 7.5);
        Vec3 eye = air.getEyePosition();
        FireballEntity fireball = FireballEntity.shoot(h.getLevel(), fire, InteractionHand.MAIN_HAND, eye.add(0, 0, 3), new Vec3(0, 0, -1.3));
        h.getLevel().addFreshEntity(fireball);
        Arrow arrow = h.spawn(EntityTypes.ARROW, new Vec3(4.0, 3.4, 4.0));
        arrow.setDeltaMovement(0, 0, -1.5);

        check(h, AirBending.blast(air, InteractionHand.MAIN_HAND, eye, new Vec3(0, 0, 1)), "blast fires");
        check(h, fireball.getDeltaMovement().z > 0.5, "fireball turned around (" + fireball.getDeltaMovement() + ")");
        check(h, arrow.getDeltaMovement().z > 0.5, "arrow turned around (" + arrow.getDeltaMovement() + ")");
        check(h, ownedBy(arrow, air), "deflected arrow now belongs to the airbender");
        fireball.discard();
        arrow.discard();
        h.succeed();
    }

    @GameTest
    public void onlyAirbendersBend(GameTestHelper h) {
        floor(h);
        ServerPlayer earth = bender(h, Element.EARTH, 2.5, 2.5);
        ServerPlayer none = bender(h, null, 5.5, 2.5);
        Vec3 fwd = new Vec3(0, 0, 1);
        for (ServerPlayer p : new ServerPlayer[] {earth, none}) {
            check(h, !AirBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), fwd), "no blast");
            check(h, !AirBending.jump(p, fwd), "no jump");
            check(h, !AirBending.shieldStart(p), "no shield");
            check(h, !AirBending.tornado(p, fwd), "no tornado");
        }
        check(h, BendingAttachments.airState(earth) == 0 && BendingAttachments.airState(none) == 0, "no air state");
        h.succeed();
    }

    @GameTest
    public void blastCooldownIsPerHand(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 1.5);
        Vec3 fwd = new Vec3(0, 0, 1);
        check(h, AirBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), fwd), "first blast");
        check(h, !AirBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), fwd), "same hand again: cooldown");
        check(h, AirBending.blast(p, InteractionHand.OFF_HAND, p.getEyePosition(), fwd), "other hand: ok");
        h.succeed();
    }

    // ------------------------------------------------------------------------------------------------- JUMP
    @GameTest(maxTicks = 80)
    public void jumpLaunchesAndCancelsFallDamage(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 4.5);
        check(h, AirBending.jump(p, new Vec3(0, 0, 1)), "jump");
        Vec3 v = p.getDeltaMovement();
        check(h, v.y > 0.9 && v.z > 0.5, "launched up and forward (" + v + ")");
        check(h, !AirBending.jump(p, new Vec3(0, 0, 1)), "cooldown");
        p.fallDistance = 10;
        h.runAfterDelay(2, () -> check(h, p.fallDistance == 0, "fall distance reset while airborne (" + p.fallDistance + ")"));
        h.runAfterDelay(AirBending.JUMP_COOLDOWN + 2, () -> check(h, AirBending.jump(p, new Vec3(0, 0, 1)), "second (mid-air) jump"));
        h.runAfterDelay(2L * AirBending.JUMP_COOLDOWN + 4, () -> {
            // mock players never tick, so they never land: out of jumps until then
            if (!p.onGround()) check(h, !AirBending.jump(p, new Vec3(0, 0, 1)), "no third jump before landing");
            h.succeed();
        });
    }

    // ----------------------------------------------------------------------------------------------- SHIELD
    @GameTest(maxTicks = 250)
    public void shieldRunsOutOfStamina(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 4.5);
        check(h, AirBending.shieldStart(p), "shield starts");
        check(h, (BendingAttachments.airState(p) & AirBending.SHIELD) != 0, "state synced");
        h.runAfterDelay(AirBending.SHIELD_MAX_STAMINA + 3, () -> {
            check(h, BendingAttachments.airState(p) == 0, "shield should have dropped (out of stamina)");
            check(h, !AirBending.shieldStart(p), "can't restart while exhausted");
            h.runAfterDelay(AirBending.EXHAUSTED_TICKS + 2, () -> {
                check(h, AirBending.shieldStart(p), "rested: works again");
                AirBending.shieldStop(p);
                check(h, BendingAttachments.airState(p) == 0, "stopped");
                h.succeed();
            });
        });
    }

    @GameTest(maxTicks = 60)
    public void shieldPushesMobsAndBouncesArrows(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 4.5);
        Pig pig = pig(h, 6, 4, true);
        Arrow arrow = h.spawn(EntityTypes.ARROW, new Vec3(4.5, 3.0, 8.0));
        arrow.setDeltaMovement(0, 0, -1.5);         // flying straight at the player
        check(h, AirBending.shieldStart(p), "shield starts");
        h.succeedWhen(() -> {
            check(h, ownedBy(arrow, p), "arrow bounced off the shield");
            double d = pig.position().distanceTo(p.position());
            check(h, d > AirBending.SHIELD_RADIUS, "pig pushed out of the shield (" + d + ")");
            AirBending.shieldStop(p);
        });
    }

    // ---------------------------------------------------------------------------------------------- TORNADO
    @GameTest(maxTicks = 80)
    public void tornadoLiftsMobs(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 0.5);
        Pig pig = pig(h, 4, 3, true);
        double startY = pig.getY();
        check(h, AirBending.tornado(p, new Vec3(0, 0, 1)), "tornado");
        check(h, !AirBending.tornado(p, new Vec3(0, 0, 1)), "only one tornado at a time");
        check(h, (BendingAttachments.airState(p) & AirBending.TORNADO) != 0, "channelling is synced");
        h.succeedWhen(() -> {
            check(h, pig.getY() > startY + 1.5, "pig lifted (" + startY + " -> " + pig.getY() + ")");
            AirBending.tornadoStop(p);
        });
    }

    @GameTest(maxTicks = 100)
    public void tornadoFollowsLookAndEndsOnStop(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 0.5);
        p.setYRot(0);                                  // facing +z
        p.setXRot(0);
        check(h, AirBending.tornado(p, p.getLookAngle()), "tornado");
        Vec3 start = AirBending.tornadoPosition(p);
        check(h, start != null && start.z > p.getZ() + 2, "spawns in front (" + start + ")");
        p.setYRot(-90);                                // turn to face +x: the tornado follows
        h.runAfterDelay(40, () -> {
            Vec3 now = AirBending.tornadoPosition(p);
            check(h, now != null, "still channelling");
            check(h, now.x > start.x + 2.5, "moved where the bender looks (" + start + " -> " + now + ")");
            check(h, AirBending.tornadoStop(p), "stop");
            check(h, AirBending.tornadoPosition(p) == null, "gone");
            check(h, (BendingAttachments.airState(p) & AirBending.TORNADO) == 0, "state cleared");
            check(h, !AirBending.tornado(p, p.getLookAngle()), "cooldown after it ends");
        });
        h.runAfterDelay(42 + AirBending.TORNADO_COOLDOWN, () -> {
            check(h, AirBending.tornado(p, p.getLookAngle()), "works again after the cooldown");
            AirBending.tornadoStop(p);
            h.succeed();
        });
    }

    @GameTest(maxTicks = 300)
    public void tornadoRunsOutOfStamina(GameTestHelper h) {
        floor(h);
        ServerPlayer p = bender(h, Element.AIR, 4.5, 0.5);
        check(h, AirBending.tornado(p, new Vec3(0, 0, 1)), "tornado");
        check(h, !AirBending.shieldStart(p), "no shield while stirring a tornado");
        h.runAfterDelay(AirBending.SHIELD_MAX_STAMINA * AirBending.TORNADO_DRAIN_EVERY / 2, () -> {
            check(h, AirBending.tornadoPosition(p) != null, "still going at half stamina");
            check(h, AirBending.stamina(p) < AirBending.SHIELD_MAX_STAMINA * 3 / 4, "stamina drains (" + AirBending.stamina(p) + ")");
        });
        h.runAfterDelay(AirBending.SHIELD_MAX_STAMINA * AirBending.TORNADO_DRAIN_EVERY + 5, () -> {
            check(h, AirBending.tornadoPosition(p) == null, "tornado ended: out of stamina");
            check(h, !AirBending.tornado(p, new Vec3(0, 0, 1)), "exhausted: no new tornado");
            check(h, !AirBending.shieldStart(p), "exhausted: no shield either");
            h.succeed();
        });
    }

    // ------------------------------------------------------------------------------------------------ blocks
    @GameTest(maxTicks = 120)
    public void airNeverChangesBlocks(GameTestHelper h) {
        floor(h);
        for (int x = 2; x < 7; x++) for (int y = 2; y < 4; y++) h.setBlock(x, y, 7, Blocks.DIRT);
        h.setBlock(2, 2, 4, Blocks.GLASS);
        h.setBlock(6, 2, 4, Blocks.OAK_PLANKS);
        h.setBlock(3, 2, 2, Blocks.TORCH);
        Map<BlockPos, BlockState> before = new HashMap<>();
        for (int x = 0; x < 9; x++) for (int y = 1; y < 7; y++) for (int z = 0; z < 9; z++) {
            BlockPos pos = new BlockPos(x, y, z);
            before.put(pos, h.getBlockState(pos));
        }
        ServerPlayer p = bender(h, Element.AIR, 4.5, 0.5);
        Vec3 fwd = new Vec3(0, 0, 1);
        check(h, AirBending.blast(p, InteractionHand.MAIN_HAND, p.getEyePosition(), fwd), "blast");
        check(h, AirBending.shieldStart(p), "shield");
        check(h, AirBending.tornado(p, fwd), "tornado (ends the shield)");
        h.runAfterDelay(60, () -> check(h, AirBending.tornadoStop(p), "tornado stops"));
        h.runAfterDelay(70, () -> {
            for (Map.Entry<BlockPos, BlockState> e : before.entrySet()) {
                check(h, h.getBlockState(e.getKey()).equals(e.getValue()), "block changed at " + e.getKey().toShortString());
            }
            h.succeed();
        });
    }
}
