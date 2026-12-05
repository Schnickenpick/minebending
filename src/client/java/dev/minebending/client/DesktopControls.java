package dev.minebending.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minebending.Minebending;
import dev.minebending.network.BendPayload.Action;
import dev.minebending.water.WaterOrbEntity;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

/**
 * Keyboard/mouse bending (non-VR players, and testing on the laptop). Everything aims with the crosshair. The same
 * four keys do different things per element (rebindable in Controls):
 * <pre>
 *        Earth           Fire                          Air                Water
 *   R    lift / throw    fire blast                    air blast          draw water / throw it
 *   X    drop            flamethrower (hold)           air shield (hold)  water shield (hold)
 *   V    pillar          fire jets (hold, mouse steer) air jump (gliding: boost)  freeze
 *   G    wall            fire nova                     tornado (hold, look steers) wave
 * </pre>
 * Fire lightning on B: hold and swirl the mouse to charge, release to strike. While charged: G = burst, sneak while
 * releasing B in a thunderstorm = call down. Sneak + hold B (without charging) = redirection stance.
 */
public final class DesktopControls {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Minebending.id("bending"));

    private static final KeyMapping MOVE_1 = key("move_1", GLFW.GLFW_KEY_R);
    private static final KeyMapping MOVE_2 = key("move_2", GLFW.GLFW_KEY_X);
    private static final KeyMapping MOVE_3 = key("move_3", GLFW.GLFW_KEY_V);
    private static final KeyMapping MOVE_4 = key("move_4", GLFW.GLFW_KEY_G);
    private static final KeyMapping MOVE_5 = key("move_5", GLFW.GLFW_KEY_B);
    private static final KeyMapping CHOOSE = key("choose_element", GLFW.GLFW_KEY_K);

    // lightning (fire, key B): hold and swirl the mouse to charge, aim, release to strike
    private static final dev.minebending.gesture.SwirlTracker SWIRL = new dev.minebending.gesture.SwirlTracker();
    private static boolean lightningHeld, lightningDone;
    private static boolean redirectHeld;           // sneak + hold B: redirection stance
    private static int lightningTicks, chargedAt = -1;
    private static float prevYaw, prevPitch;

    /** Ticks until we check whether to show the element screen after joining (attachments sync shortly after join). */
    private static int joinCheck = -1;

    /** Throw speed in "hand m/s" so the server scales it like a VR punch (~2 blocks/tick). */
    private static final double DESKTOP_THROW_SPEED = 7.0;

    private static boolean flameSent, jetsSent;
    private static boolean shieldSent, waterShieldSent, tornadoSent;

    private DesktopControls() {}

    private static KeyMapping key(String name, int glfwKey) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minebending." + name, InputConstants.Type.KEYSYM, glfwKey, CATEGORY));
    }

    public static void init() {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> joinCheck = 40);
    }

    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p != null && joinCheck >= 0 && --joinCheck < 0 && mc.gui.screen() == null
                && dev.minebending.bending.BendingAttachments.element(p) == null) {
            mc.gui.setScreen(new dev.minebending.client.gui.ElementScreen());      // first time here: pick an element
        }
        while (CHOOSE.consumeClick()) {
            if (p != null && mc.gui.screen() == null) mc.gui.setScreen(new dev.minebending.client.gui.ElementScreen());
        }
        if (p == null || mc.gui.screen() != null) {
            drain();
            stopChannels();
            stopLightning();
            stopAir();
            stopWater();
            return;
        }
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        if (ClientBending.isEarthbender()) earth(eye, look);
        else if (ClientBending.isFirebender()) fire(p, eye, look);
        else if (ClientBending.isAirbender()) air(eye, look);
        else if (ClientBending.isWaterbender()) water(eye, look);
        else drain();
        if (!ClientBending.isFirebender()) {
            stopChannels();
            stopLightning();
        }
        if (!ClientBending.isAirbender()) stopAir();
        if (!ClientBending.isWaterbender()) stopWater();
    }

    private static void earth(Vec3 eye, Vec3 look) {
        while (MOVE_1.consumeClick()) {
            if (ClientBending.heldBlock(InteractionHand.MAIN_HAND) != null) {
                ClientBending.send(Action.THROW, InteractionHand.MAIN_HAND, eye, look, look.scale(DESKTOP_THROW_SPEED));
            } else {
                ClientBending.send(Action.LIFT, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            }
        }
        while (MOVE_2.consumeClick()) ClientBending.send(Action.DROP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        while (MOVE_3.consumeClick()) ClientBending.send(Action.PILLAR, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        while (MOVE_4.consumeClick()) ClientBending.send(Action.WALL, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
    }

    private static void fire(LocalPlayer p, Vec3 eye, Vec3 look) {
        while (MOVE_1.consumeClick()) {
            // launch from the right hand, aimed at the crosshair point so it hits what you look at
            Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(0.3);
            Vec3 from = eye.add(side).add(0, -0.25, 0);
            Vec3 target = eye.add(look.scale(30));
            ClientBending.send(Action.FIRE_BLAST, InteractionHand.MAIN_HAND, from, target.subtract(from).normalize(), Vec3.ZERO);
        }
        tickRedirect(p, eye, look);
        tickLightning(p, eye, look);
        boolean busy = lightningHeld || redirectHeld;   // lightning takes both hands: no other fire moves meanwhile
        while (MOVE_4.consumeClick()) {
            if (lightningHeld && !lightningDone && chargedAt >= 0) {
                // G while holding a full charge: discharge it all around you (burst)
                ClientBending.send(Action.LIGHTNING_BURST, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
                lightningDone = true;
            } else if (!busy) {
                ClientBending.send(Action.NOVA, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            }
        }
        while (MOVE_2.consumeClick()) { }
        while (MOVE_3.consumeClick()) { }

        // hold-to-channel moves
        boolean flame = MOVE_2.isDown() && !busy;
        if (flame != flameSent) {
            ClientBending.send(flame ? Action.FLAME_START : Action.FLAME_STOP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            flameSent = flame;
        }
        if (busy) return;

        boolean jets = MOVE_3.isDown();
        if (jets != jetsSent) {
            ClientBending.send(jets ? Action.JETS_START : Action.JETS_STOP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            jetsSent = jets;
        }
        if (jets && ClientBending.jetsActive()) {
            // mostly up, drifting where you look
            Vec3 flat = new Vec3(look.x, 0, look.z);
            ClientBending.applyJetThrust(p, new Vec3(flat.x * 0.8, 1.0, flat.z * 0.8));
        }
    }

    private static void air(Vec3 eye, Vec3 look) {
        while (MOVE_1.consumeClick()) {
            // push from the right hand, aimed at the crosshair point
            Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(0.3);
            Vec3 from = eye.add(side).add(0, -0.25, 0);
            Vec3 target = eye.add(look.scale(20));
            ClientBending.send(Action.AIR_BLAST, InteractionHand.MAIN_HAND, from, target.subtract(from).normalize(), Vec3.ZERO);
        }
        LocalPlayer p = Minecraft.getInstance().player;
        while (MOVE_3.consumeClick()) {
            // on the glider, V is a gust boost instead of a jump
            if (p != null && dev.minebending.air.Glider.isGliding(p)) ClientGlider.boost(p, look);
            else ClientBending.send(Action.AIR_JUMP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        }
        while (MOVE_4.consumeClick()) { }
        while (MOVE_2.consumeClick()) { }

        boolean shield = MOVE_2.isDown();
        if (shield != shieldSent) {
            ClientBending.send(shield ? Action.SHIELD_START : Action.SHIELD_STOP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            shieldSent = shield;
        }
        // tornado: hold G to channel, it follows where you look; release to let it go
        boolean tornado = MOVE_4.isDown();
        if (tornado != tornadoSent) {
            ClientBending.send(tornado ? Action.TORNADO : Action.TORNADO_STOP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            tornadoSent = tornado;
        }
    }

    private static void stopAir() {
        if (shieldSent) ClientBending.send(Action.SHIELD_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        if (tornadoSent) ClientBending.send(Action.TORNADO_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        shieldSent = tornadoSent = false;
    }

    private static void water(Vec3 eye, Vec3 look) {
        while (MOVE_1.consumeClick()) {
            WaterOrbEntity orb = ClientBending.heldOrb(InteractionHand.MAIN_HAND);
            if (orb != null) {
                // throw from where the orb floats towards the crosshair point
                Vec3 from = orb.position().add(0, orb.getBbHeight() / 2, 0);
                Vec3 dir = eye.add(look.scale(30)).subtract(from).normalize();
                ClientBending.send(Action.WATER_THROW, InteractionHand.MAIN_HAND, eye, look, dir.scale(DESKTOP_THROW_SPEED));
            } else {
                ClientBending.send(Action.WATER_DRAW, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            }
        }
        while (MOVE_3.consumeClick()) ClientBending.send(Action.FREEZE, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        while (MOVE_4.consumeClick()) ClientBending.send(Action.WAVE, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        while (MOVE_2.consumeClick()) { }

        boolean shield = MOVE_2.isDown();        // hold to channel
        if (shield != waterShieldSent) {
            ClientBending.send(shield ? Action.WATER_SHIELD_START : Action.WATER_SHIELD_STOP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            waterShieldSent = shield;
        }
    }

    private static void stopWater() {
        if (waterShieldSent) ClientBending.send(Action.WATER_SHIELD_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        waterShieldSent = false;
    }

    private static void tickLightning(LocalPlayer p, Vec3 eye, Vec3 look) {
        while (MOVE_5.consumeClick()) { }
        boolean down = MOVE_5.isDown();
        if (down && !lightningHeld && !redirectHeld) {
            lightningHeld = true;
            lightningDone = false;
            lightningTicks = 0;
            chargedAt = -1;
            SWIRL.reset();
            int charge = dev.minebending.fire.FireBending.lightningChargeTicks(p.level());
            SWIRL.chargeTicks = charge;
            SWIRL.minTurn = charge < dev.minebending.fire.FireBending.LIGHTNING_CHARGE ? 1.5 * Math.PI : 3 * Math.PI;
            prevYaw = p.getYRot();
            prevPitch = p.getXRot();
            stopChannels();
            ClientBending.send(Action.LIGHTNING_CHARGE, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        }
        if (!lightningHeld) return;
        lightningTicks++;
        double dYaw = net.minecraft.util.Mth.wrapDegrees(p.getYRot() - prevYaw), dPitch = p.getXRot() - prevPitch;
        prevYaw = p.getYRot();
        prevPitch = p.getXRot();
        if (!lightningDone) {
            dev.minebending.gesture.SwirlTracker.Result r = SWIRL.tick(dYaw, dPitch);
            if (r == dev.minebending.gesture.SwirlTracker.Result.BROKEN) cancelLightning();          // fizzle
            else if (r == dev.minebending.gesture.SwirlTracker.Result.CHARGED && chargedAt < 0) chargedAt = lightningTicks;
            if (chargedAt >= 0 && lightningTicks - chargedAt > 60) cancelLightning();                // held too long: overload
        }
        if (!down) {
            if (!lightningDone) {
                if (chargedAt >= 0 && Minecraft.getInstance().options.keyShift.isDown() && p.level().isThundering()) {
                    // sneak while letting go in a thunderstorm: call the bolt down from the sky onto the crosshair spot
                    ClientBending.send(Action.LIGHTNING_CALL_DOWN, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
                } else if (chargedAt >= 0) {
                    Vec3 side = new Vec3(-look.z, 0, look.x).normalize().scale(0.3);
                    Vec3 from = eye.add(side).add(0, -0.2, 0);
                    Vec3 dir = eye.add(look.scale(40)).subtract(from).normalize();
                    ClientBending.send(Action.LIGHTNING_STRIKE, InteractionHand.MAIN_HAND, from, dir, Vec3.ZERO);
                } else {
                    cancelLightning();
                }
            }
            lightningHeld = false;
        }
    }

    /**
     * Redirection stance: sneak and hold B (instead of charging). Stand facing the bender who's about to strike; their
     * bolt goes back out where you look. Let go of B to leave the stance.
     */
    private static void tickRedirect(LocalPlayer p, Vec3 eye, Vec3 look) {
        boolean down = MOVE_5.isDown();
        if (down && !redirectHeld && !lightningHeld && Minecraft.getInstance().options.keyShift.isDown()) {
            redirectHeld = true;
            stopChannels();
            ClientBending.send(Action.REDIRECT_START, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        } else if (redirectHeld && !down) {
            stopRedirect();
        }
    }

    private static void stopRedirect() {
        if (redirectHeld) ClientBending.send(Action.REDIRECT_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        redirectHeld = false;
    }

    /** Abort a lightning charge (menu opened, element changed). */
    private static void stopLightning() {
        if (lightningHeld && !lightningDone) cancelLightning();
        lightningHeld = false;
        stopRedirect();
    }

    private static void cancelLightning() {
        ClientBending.send(Action.LIGHTNING_CANCEL, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        lightningDone = true;
    }

    /** Make sure no flame/jets keep running when a menu opens or the element changes. */
    private static void stopChannels() {
        if (flameSent) ClientBending.send(Action.FLAME_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        if (jetsSent) ClientBending.send(Action.JETS_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        flameSent = jetsSent = false;
    }

    private static void drain() {
        while (MOVE_5.consumeClick()) { }
        while (MOVE_1.consumeClick()) { }
        while (MOVE_2.consumeClick()) { }
        while (MOVE_3.consumeClick()) { }
        while (MOVE_4.consumeClick()) { }
    }
}
