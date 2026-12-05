package dev.minebending.client.vr;

import dev.minebending.Minebending;
import dev.minebending.client.ClientBending;
import dev.minebending.earth.EarthBending;
import dev.minebending.gesture.GestureEvent;
import dev.minebending.gesture.GestureRecognizer;
import dev.minebending.gesture.Vec;
import dev.minebending.network.BendPayload.Action;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;
import org.vivecraft.api.client.HeldInteractModule;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.data.VRBodyPart;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

/**
 * VR earthbending. Only loaded when Vivecraft is installed (see MinebendingClient).
 *
 * <p>While an earthbender's hand is empty, its grip button belongs to bending (Vivecraft's "interact" for that hand,
 * instead of scrolling the hotbar). Hand poses go into the {@link GestureRecognizer} every tick; recognized gestures
 * are sent to the server, which validates and performs them.
 */
public final class VrBending {
    private static final Map<InteractionHand, Boolean> GRIP = new EnumMap<>(InteractionHand.class);
    private static final GestureRecognizer RECOGNIZER = new GestureRecognizer();

    private VrBending() {}

    public static void init() {
        GRIP.put(InteractionHand.MAIN_HAND, false);
        GRIP.put(InteractionHand.OFF_HAND, false);
        VRClientAPI.instance().addClientRegistrationHandler(event -> event.registerInteractModules(new GripModule()));
        Minebending.LOGGER.info("Minebending: Vivecraft found, VR gestures enabled");
    }

    /** Grip handling: active for an earthbender's empty hand while VR is running. */
    private static final class GripModule implements HeldInteractModule {
        private static final Identifier ID = Minebending.id("earthbending_grip");

        @Override
        public Identifier getId() { return ID; }

        @Override
        public boolean isActive(LocalPlayer player, InteractionHand hand, Vec3 handPos) {
            return ClientBending.isEarthbender() && player.getItemInHand(hand).isEmpty();
        }

        @Override
        public boolean onPress(LocalPlayer player, InteractionHand hand) {
            GRIP.put(hand, true);
            return true;
        }

        @Override
        public boolean onHoldTick(LocalPlayer player, InteractionHand hand) {
            return true;
        }

        @Override
        public void onRelease(LocalPlayer player, InteractionHand hand) {
            GRIP.put(hand, false);
        }

        @Override
        public void reset(LocalPlayer player, InteractionHand hand) {
            GRIP.put(hand, false);
        }

        @Override
        public boolean swingsArm() { return false; }
    }

    /** Every client tick. */
    public static void tick(Minecraft mc) {
        VRClientAPI api = VRClientAPI.instance();
        if (mc.player == null || !api.isVRActive() || !ClientBending.isEarthbender()) {
            RECOGNIZER.reset();
            return;
        }
        VRPose room = api.getPostTickRoomPose();
        VRPose world = api.getPostTickWorldPose();
        if (room == null || world == null) return;

        GestureRecognizer.Sample main = sample(room, world, InteractionHand.MAIN_HAND);
        GestureRecognizer.Sample off = sample(room, world, InteractionHand.OFF_HAND);
        for (GestureEvent e : RECOGNIZER.tick(main, off)) {
            InteractionHand hand = e.hand() == GestureEvent.Hand.MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            VRBodyPartData h = world.getHand(hand);
            switch (e.type()) {
                case LIFT -> ClientBending.send(Action.LIFT, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case PILLAR -> ClientBending.send(Action.PILLAR, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case WALL -> {
                    VRBodyPartData head = world.getHead();
                    ClientBending.send(Action.WALL, hand, head.getPos(), head.getDir(), Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand.ordinal() == 0 ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND), 0.05f);
                }
                case THROW -> ClientBending.send(Action.THROW, hand, h.getPos(), h.getDir(), toVec3(e.velocity()));
                case DROP -> ClientBending.send(Action.DROP, hand, h.getPos(), h.getDir(), Vec3.ZERO);
            }
            api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.05f);
        }
    }

    private static GestureRecognizer.Sample sample(VRPose room, VRPose world, InteractionHand hand) {
        VRBodyPartData r = room.getHand(hand);
        VRBodyPartData w = world.getHand(hand);
        boolean holding = ClientBending.heldBlock(hand) != null;
        boolean aiming = !holding && ClientBending.aimsAtBendable(w.getPos(), w.getDir(), EarthBending.REACH);
        return new GestureRecognizer.Sample(GRIP.getOrDefault(hand, false), toVec(r.getPos()), toVec(w.getPos()), holding, aiming);
    }

    private static Vec toVec(Vec3 v) { return new Vec(v.x, v.y, v.z); }

    private static Vec3 toVec3(Vec v) { return new Vec3(v.x(), v.y(), v.z()); }
}
