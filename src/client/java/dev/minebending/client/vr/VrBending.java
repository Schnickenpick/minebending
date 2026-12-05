package dev.minebending.client.vr;

import dev.minebending.Minebending;
import dev.minebending.client.ClientBending;
import dev.minebending.earth.EarthBending;
import dev.minebending.client.fx.FireFx;
import dev.minebending.client.fx.WaterFx;
import dev.minebending.gesture.FireGestureRecognizer;
import dev.minebending.gesture.GestureEvent;
import dev.minebending.gesture.GestureRecognizer;
import dev.minebending.gesture.Vec;
import dev.minebending.gesture.WaterGestureRecognizer;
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
 * VR bending (earth, fire, water). Only loaded when Vivecraft is installed (see MinebendingClient).
 *
 * <p>While an earthbender's hand is empty, its grip button belongs to bending (Vivecraft's "interact" for that hand,
 * instead of scrolling the hotbar). Hand poses go into the {@link GestureRecognizer} every tick; recognized gestures
 * are sent to the server, which validates and performs them.
 */
public final class VrBending {
    private static final Map<InteractionHand, Boolean> GRIP = new EnumMap<>(InteractionHand.class);
    private static final GestureRecognizer RECOGNIZER = new GestureRecognizer();
    private static final FireGestureRecognizer FIRE = new FireGestureRecognizer();
    private static final WaterGestureRecognizer WATER = new WaterGestureRecognizer();

    private VrBending() {}

    public static void init() {
        GRIP.put(InteractionHand.MAIN_HAND, false);
        GRIP.put(InteractionHand.OFF_HAND, false);
        VRClientAPI.instance().addClientRegistrationHandler(event -> event.registerInteractModules(new GripModule()));
        Minebending.LOGGER.info("Minebending: Vivecraft found, VR gestures enabled");
    }

    /** Grip handling: active for an earthbender's empty hand while VR is running. */
    private static final class GripModule implements HeldInteractModule {
        private static final Identifier ID = Minebending.id("bending_grip");

        @Override
        public Identifier getId() { return ID; }

        @Override
        public boolean isActive(LocalPlayer player, InteractionHand hand, Vec3 handPos) {
            return (ClientBending.isEarthbender() || ClientBending.isFirebender() || ClientBending.isWaterbender())
                    && player.getItemInHand(hand).isEmpty();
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
        boolean active = mc.player != null && api.isVRActive();
        if (!active || !ClientBending.isFirebender()) stopFire();
        if (!active || !ClientBending.isEarthbender()) RECOGNIZER.reset();
        if (!active || !ClientBending.isWaterbender()) stopWater();
        if (!active) return;
        VRPose room = api.getPostTickRoomPose();
        VRPose world = api.getPostTickWorldPose();
        if (room == null || world == null) return;
        if (ClientBending.isFirebender()) {
            tickFire(mc, api, room, world);
            return;
        }
        if (ClientBending.isWaterbender()) {
            tickWater(mc, api, room, world);
            return;
        }
        if (!ClientBending.isEarthbender()) return;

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

    // ------------------------------------------------------------------------------------------------ fire
    private static void tickFire(Minecraft mc, VRClientAPI api, VRPose room, VRPose world) {
        Vec head = toVec(room.getHead().getPos());
        FireGestureRecognizer.Sample main = fireSample(room, InteractionHand.MAIN_HAND, head);
        FireGestureRecognizer.Sample off = fireSample(room, InteractionHand.OFF_HAND, head);
        for (FireGestureRecognizer.Event e : FIRE.tick(main, off)) {
            InteractionHand hand = e.hand() == FireGestureRecognizer.Hand.MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            VRBodyPartData h = world.getHand(hand);
            switch (e.type()) {
                case BLAST -> ClientBending.send(Action.FIRE_BLAST, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case FLAME_START -> ClientBending.send(Action.FLAME_START, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case FLAME_STOP -> ClientBending.send(Action.FLAME_STOP, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case JETS_START -> ClientBending.send(Action.JETS_START, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case JETS_STOP -> ClientBending.send(Action.JETS_STOP, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case NOVA -> {
                    ClientBending.send(Action.NOVA, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(InteractionHand.OFF_HAND), 0.1f);
                }
            }
            api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.05f);
        }
        // thrust: the jets push opposite to where the hands point (point down = go up, tilt = steer)
        if (FIRE.jetsActive() && ClientBending.jetsActive()) {
            Vec3 push = world.getHand(InteractionHand.MAIN_HAND).getDir().add(world.getHand(InteractionHand.OFF_HAND).getDir()).scale(-0.5);
            ClientBending.applyJetThrust(mc.player, push);
        }
        // flames flicker in a gripping hand: fire is ready
        if (mc.level != null) {
            for (InteractionHand hand : InteractionHand.values()) {
                if (GRIP.getOrDefault(hand, false)) FireFx.palm(mc.level, world.getHand(hand).getPos());
            }
        }
    }

    private static FireGestureRecognizer.Sample fireSample(VRPose room, InteractionHand hand, Vec head) {
        VRBodyPartData r = room.getHand(hand);
        return new FireGestureRecognizer.Sample(GRIP.getOrDefault(hand, false), toVec(r.getPos()), toVec(r.getDir()), head);
    }

    private static void stopFire() {
        for (FireGestureRecognizer.Event e : FIRE.reset()) {
            Action a = e.type() == FireGestureRecognizer.Type.JETS_STOP ? Action.JETS_STOP : Action.FLAME_STOP;
            ClientBending.send(a, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        }
    }

    // ----------------------------------------------------------------------------------------------- water
    private static void tickWater(Minecraft mc, VRClientAPI api, VRPose room, VRPose world) {
        WaterGestureRecognizer.Sample main = waterSample(room, world, InteractionHand.MAIN_HAND);
        WaterGestureRecognizer.Sample off = waterSample(room, world, InteractionHand.OFF_HAND);
        for (WaterGestureRecognizer.Event e : WATER.tick(main, off)) {
            InteractionHand hand = e.hand() == WaterGestureRecognizer.Hand.MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            VRBodyPartData h = world.getHand(hand);
            VRBodyPartData head = world.getHead();
            switch (e.type()) {
                case DRAW -> ClientBending.send(Action.WATER_DRAW, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case THROW -> ClientBending.send(Action.WATER_THROW, hand, h.getPos(), h.getDir(), toVec3(e.vector()));
                case DROP -> ClientBending.send(Action.WATER_DROP, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                case WAVE -> {
                    Vec3 dir = toVec3(e.vector());
                    ClientBending.send(Action.WAVE, hand, head.getPos(), dir.lengthSqr() > 1e-4 ? dir : head.getDir(), Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(InteractionHand.OFF_HAND), 0.08f);
                }
                case FREEZE -> {
                    ClientBending.send(Action.FREEZE, hand, head.getPos(), head.getDir(), Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(InteractionHand.OFF_HAND), 0.1f);
                }
                case SHIELD_START -> ClientBending.send(Action.SHIELD_START, hand, head.getPos(), head.getDir(), Vec3.ZERO);
                case SHIELD_STOP -> ClientBending.send(Action.SHIELD_STOP, hand, head.getPos(), head.getDir(), Vec3.ZERO);
            }
            api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.05f);
        }
        // droplets in a gripping hand: water is ready
        if (mc.level != null) {
            for (InteractionHand hand : InteractionHand.values()) {
                if (GRIP.getOrDefault(hand, false)) WaterFx.palm(mc.level, world.getHand(hand).getPos());
            }
        }
    }

    private static WaterGestureRecognizer.Sample waterSample(VRPose room, VRPose world, InteractionHand hand) {
        VRBodyPartData r = room.getHand(hand);
        VRBodyPartData w = world.getHand(hand);
        boolean holding = ClientBending.heldOrb(hand) != null;
        boolean grip = GRIP.getOrDefault(hand, false);
        // the raycast only matters while gripping with an empty hand
        boolean aiming = grip && !holding && ClientBending.aimsAtWater(w.getPos(), w.getDir());
        return new WaterGestureRecognizer.Sample(grip, toVec(r.getPos()), toVec(w.getPos()), holding, aiming);
    }

    private static void stopWater() {
        for (WaterGestureRecognizer.Event e : WATER.reset()) {
            if (e.type() == WaterGestureRecognizer.Type.SHIELD_STOP) {
                ClientBending.send(Action.SHIELD_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
            }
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
