package dev.minebending.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.minebending.Minebending;
import dev.minebending.network.BendPayload.Action;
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
 *        Earth              Fire                                   Air
 *   R    lift / throw       fire blast                             air blast
 *   X    drop               flamethrower (hold)                    air shield (hold)
 *   V    pillar             fire jets (hold, steer with the mouse) air jump
 *   G    wall               fire nova                              tornado
 * </pre>
 */
public final class DesktopControls {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Minebending.id("bending"));

    private static final KeyMapping MOVE_1 = key("move_1", GLFW.GLFW_KEY_R);
    private static final KeyMapping MOVE_2 = key("move_2", GLFW.GLFW_KEY_X);
    private static final KeyMapping MOVE_3 = key("move_3", GLFW.GLFW_KEY_V);
    private static final KeyMapping MOVE_4 = key("move_4", GLFW.GLFW_KEY_G);

    /** Throw speed in "hand m/s" so the server scales it like a VR punch (~2 blocks/tick). */
    private static final double DESKTOP_THROW_SPEED = 7.0;

    private static boolean flameSent, jetsSent;
    private static boolean shieldSent;

    private DesktopControls() {}

    private static KeyMapping key(String name, int glfwKey) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minebending." + name, InputConstants.Type.KEYSYM, glfwKey, CATEGORY));
    }

    public static void init() {}

    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gui.screen() != null) {
            drain();
            stopChannels();
            stopAir();
            return;
        }
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        if (ClientBending.isEarthbender()) earth(eye, look);
        else if (ClientBending.isFirebender()) fire(p, eye, look);
        else if (ClientBending.isAirbender()) air(eye, look);
        else drain();
        if (!ClientBending.isFirebender()) stopChannels();
        if (!ClientBending.isAirbender()) stopAir();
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
        while (MOVE_4.consumeClick()) ClientBending.send(Action.NOVA, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        while (MOVE_2.consumeClick()) { }
        while (MOVE_3.consumeClick()) { }

        // hold-to-channel moves
        boolean flame = MOVE_2.isDown();
        if (flame != flameSent) {
            ClientBending.send(flame ? Action.FLAME_START : Action.FLAME_STOP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            flameSent = flame;
        }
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
        while (MOVE_3.consumeClick()) ClientBending.send(Action.AIR_JUMP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        while (MOVE_4.consumeClick()) ClientBending.send(Action.TORNADO, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        while (MOVE_2.consumeClick()) { }

        boolean shield = MOVE_2.isDown();
        if (shield != shieldSent) {
            ClientBending.send(shield ? Action.SHIELD_START : Action.SHIELD_STOP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            shieldSent = shield;
        }
    }

    private static void stopAir() {
        if (shieldSent) ClientBending.send(Action.SHIELD_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        shieldSent = false;
    }

    /** Make sure no flame/jets keep running when a menu opens or the element changes. */
    private static void stopChannels() {
        if (flameSent) ClientBending.send(Action.FLAME_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        if (jetsSent) ClientBending.send(Action.JETS_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        flameSent = jetsSent = false;
    }

    private static void drain() {
        while (MOVE_1.consumeClick()) { }
        while (MOVE_2.consumeClick()) { }
        while (MOVE_3.consumeClick()) { }
        while (MOVE_4.consumeClick()) { }
    }
}
