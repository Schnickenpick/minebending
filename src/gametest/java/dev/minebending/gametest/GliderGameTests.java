package dev.minebending.gametest;

import dev.minebending.air.Glider;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.registry.ModItems;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Aang's glider on a real (headless) server. Mock players never tick, so "airborne" is set by hand. */
public class GliderGameTests {
    private static ServerPlayer player(GameTestHelper h, Element element, double x, double z) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        p.snapTo(h.absoluteVec(new Vec3(x, 4, z)));
        p.setOnGround(false);
        if (element != null) p.setAttached(BendingAttachments.ELEMENT, element);
        return p;
    }

    private static void check(GameTestHelper h, boolean condition, String message) {
        if (!condition) throw h.assertionException(Component.literal(message));
    }

    @GameTest
    public void gliderItemIsRegistered(GameTestHelper h) {
        check(h, BuiltInRegistries.ITEM.getKey(ModItems.GLIDER).toString().equals("minebending:glider"), "id is minebending:glider");
        check(h, new ItemStack(ModItems.GLIDER).getMaxDamage() == Glider.DURABILITY, "has durability");
        h.succeed();
    }

    @GameTest
    public void anyoneHoldingTheGliderCanGlide(GameTestHelper h) {
        ServerPlayer none = player(h, null, 2.5, 2.5);
        check(h, !none.tryToStartFallFlying(), "no glider: no gliding");
        none.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK));
        check(h, !none.tryToStartFallFlying(), "a stick doesn't glide");
        none.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(ModItems.GLIDER));
        check(h, none.tryToStartFallFlying(), "glider in the off hand: glides");
        check(h, Glider.isGliding(none), "gliding on the glider");
        check(h, Glider.close(none), "fold it");
        check(h, !none.isFallFlying(), "stopped gliding");
        check(h, !Glider.close(none), "nothing to fold");
        h.succeed();
    }

    @GameTest
    public void noGlidingOnTheGround(GameTestHelper h) {
        ServerPlayer p = player(h, Element.AIR, 2.5, 2.5);
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.GLIDER));
        p.setOnGround(true);
        check(h, !p.tryToStartFallFlying(), "on the ground");
        h.succeed();
    }

    @GameTest
    public void onlyNonAirbendersWearTheGliderOut(GameTestHelper h) {
        ServerPlayer air = player(h, Element.AIR, 2.5, 2.5);
        ServerPlayer earth = player(h, Element.EARTH, 5.5, 2.5);
        for (ServerPlayer p : new ServerPlayer[] {air, earth}) {
            p.getAbilities().instabuild = false;  // creative players never wear items out
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.GLIDER));
        }
        for (int i = 0; i < 5; i++) {            // what the elytra hook does every second of gliding
            check(h, Glider.useGlider(air, true), "airbender glides");
            check(h, Glider.useGlider(earth, true), "earthbender glides");
        }
        check(h, air.getMainHandItem().getDamageValue() == 0, "airbender: no wear (" + air.getMainHandItem().getDamageValue() + ")");
        check(h, earth.getMainHandItem().getDamageValue() == 5, "others: 1 per second (" + earth.getMainHandItem().getDamageValue() + ")");
        h.succeed();
    }

    @GameTest
    public void almostBrokenGliderStopsWorking(GameTestHelper h) {
        ServerPlayer p = player(h, null, 2.5, 2.5);
        ItemStack worn = new ItemStack(ModItems.GLIDER);
        worn.setDamageValue(Glider.DURABILITY - 1);
        p.setItemInHand(InteractionHand.MAIN_HAND, worn);
        check(h, !p.tryToStartFallFlying(), "a glider about to break doesn't glide (like an elytra)");
        h.succeed();
    }

    @GameTest(maxTicks = 60)
    public void airbenderBoost(GameTestHelper h) {
        ServerPlayer air = player(h, Element.AIR, 2.5, 2.5);
        ServerPlayer fire = player(h, Element.FIRE, 5.5, 2.5);
        Vec3 fwd = new Vec3(0, 0, 1);
        check(h, !Glider.boost(air, fwd), "not gliding: no boost");
        for (ServerPlayer p : new ServerPlayer[] {air, fire}) {
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModItems.GLIDER));
            check(h, p.tryToStartFallFlying(), "glides");
            p.setDeltaMovement(0, -0.1, 0.5);
        }
        check(h, Glider.boost(air, fwd), "airbender boosts");
        check(h, air.getDeltaMovement().z > 1.2, "faster forward (" + air.getDeltaMovement() + ")");
        check(h, !Glider.boost(air, fwd), "cooldown");
        check(h, !Glider.boost(fire, fwd), "only airbenders can boost");
        h.runAfterDelay(Glider.BOOST_COOLDOWN + 1, () -> {
            air.setDeltaMovement(0, 0, 2.0);
            check(h, Glider.boost(air, fwd), "boost again after the cooldown");
            check(h, air.getDeltaMovement().length() <= Glider.BOOST_MAX_SPEED + 1e-6, "speed capped");
            h.succeed();
        });
    }

    @GameTest
    public void airbendersSinkSlower(GameTestHelper h) {
        Vec3 falling = new Vec3(0.8, -0.3, 0);
        Vec3 air = Glider.tune(falling, true);
        Vec3 plain = Glider.tune(falling, false);
        check(h, air.y > falling.y && air.y > plain.y, "airbender floats (" + air + " vs " + plain + ")");
        check(h, air.x >= plain.x, "airbender keeps speed better");
        check(h, Glider.tune(new Vec3(0.5, 0.2, 0), true).y == 0.2, "no extra lift while climbing");
        h.succeed();
    }
}
