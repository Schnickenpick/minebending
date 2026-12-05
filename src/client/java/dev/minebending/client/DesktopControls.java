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
 * Keyboard/mouse bending (non-VR players, and testing on the laptop). Everything aims with the crosshair:
 * R lift a block (press again to throw it), X drop it, V pillar, G wall. Rebindable in Controls.
 */
public final class DesktopControls {
    private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Minebending.id("bending"));

    private static final KeyMapping LIFT_THROW = key("earth_lift_throw", GLFW.GLFW_KEY_R);
    private static final KeyMapping DROP = key("earth_drop", GLFW.GLFW_KEY_X);
    private static final KeyMapping PILLAR = key("earth_pillar", GLFW.GLFW_KEY_V);
    private static final KeyMapping WALL = key("earth_wall", GLFW.GLFW_KEY_G);

    /** Throw speed in "hand m/s" so the server scales it like a VR punch (~2 blocks/tick). */
    private static final double DESKTOP_THROW_SPEED = 7.0;

    private DesktopControls() {}

    private static KeyMapping key(String name, int glfwKey) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.minebending." + name, InputConstants.Type.KEYSYM, glfwKey, CATEGORY));
    }

    public static void init() {}

    public static void tick(Minecraft mc) {
        LocalPlayer p = mc.player;
        if (p == null || mc.gui.screen() != null) {
            drain();
            return;
        }
        boolean earth = ClientBending.isEarthbender();
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        while (LIFT_THROW.consumeClick()) {
            if (!earth) continue;
            if (ClientBending.heldBlock(InteractionHand.MAIN_HAND) != null) {
                ClientBending.send(Action.THROW, InteractionHand.MAIN_HAND, eye, look, look.scale(DESKTOP_THROW_SPEED));
            } else {
                ClientBending.send(Action.LIFT, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
            }
        }
        while (DROP.consumeClick()) {
            if (earth) ClientBending.send(Action.DROP, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        }
        while (PILLAR.consumeClick()) {
            if (earth) ClientBending.send(Action.PILLAR, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        }
        while (WALL.consumeClick()) {
            if (earth) ClientBending.send(Action.WALL, InteractionHand.MAIN_HAND, eye, look, Vec3.ZERO);
        }
    }

    private static void drain() {
        while (LIFT_THROW.consumeClick()) { }
        while (DROP.consumeClick()) { }
        while (PILLAR.consumeClick()) { }
        while (WALL.consumeClick()) { }
    }
}
