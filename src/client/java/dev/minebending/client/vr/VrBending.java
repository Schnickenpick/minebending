package dev.minebending.client.vr;

import dev.minebending.Minebending;
import dev.minebending.client.ClientBending;
import dev.minebending.client.ClientGlider;
import dev.minebending.gesture.GliderGestureRecognizer;
import dev.minebending.earth.EarthBending;
import dev.minebending.client.fx.AirFx;
import dev.minebending.client.fx.FireFx;
import dev.minebending.client.fx.WaterFx;
import dev.minebending.gesture.AirGestureRecognizer;
import dev.minebending.gesture.FireGestureRecognizer;
import dev.minebending.gesture.LightningGestureRecognizer;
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
 * VR bending (earth, fire, air, water). Only loaded when Vivecraft is installed (see MinebendingClient).
 *
 * <p>While an earthbender's hand is empty, its grip button belongs to bending (Vivecraft's "interact" for that hand,
 * instead of scrolling the hotbar). Hand poses go into the {@link GestureRecognizer} every tick; recognized gestures
 * are sent to the server, which validates and performs them.
 */
public final class VrBending {
    private static final Map<InteractionHand, Boolean> GRIP = new EnumMap<>(InteractionHand.class);
    private static final GestureRecognizer RECOGNIZER = new GestureRecognizer();
    private static final FireGestureRecognizer FIRE = new FireGestureRecognizer();
    private static final LightningGestureRecognizer LIGHTNING = new LightningGestureRecognizer();
    private static final AirGestureRecognizer AIR = new AirGestureRecognizer();
    private static final WaterGestureRecognizer WATER = new WaterGestureRecognizer();
    private static final dev.minebending.gesture.RedirectStanceRecognizer REDIRECT = new dev.minebending.gesture.RedirectStanceRecognizer();
    private static final GliderGestureRecognizer GLIDER = new GliderGestureRecognizer();

    private VrBending() {}

    public static void init() {
        GRIP.put(InteractionHand.MAIN_HAND, false);
        GRIP.put(InteractionHand.OFF_HAND, false);
        VRClientAPI.instance().addClientRegistrationHandler(event -> event.registerInteractModules(new GripModule()));
        dev.minebending.client.render.LightningChargeRenderer.localFingertip = VrBending::renderFingertip;
        Minebending.LOGGER.info("Minebending: Vivecraft found, VR gestures enabled");
    }

    /** Grip handling: active for an earthbender's empty hand while VR is running. */
    private static final class GripModule implements HeldInteractModule {
        private static final Identifier ID = Minebending.id("bending_grip");

        @Override
        public Identifier getId() { return ID; }

        @Override
        public boolean isActive(LocalPlayer player, InteractionHand hand, Vec3 handPos) {
            return (ClientBending.isEarthbender() || ClientBending.isFirebender() || ClientBending.isAirbender() || ClientBending.isWaterbender())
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
        if (!active || !ClientBending.isAirbender()) stopAir();
        if (!active || !ClientBending.isWaterbender()) stopWater();
        if (!active || !ClientBending.isEarthbender()) RECOGNIZER.reset();
        if (!active) {
            GLIDER.reset();
            return;
        }
        VRPose room = api.getPostTickRoomPose();
        VRPose world = api.getPostTickWorldPose();
        if (room == null || world == null) return;
        tickGlider(mc, api, room, world);
        if (ClientBending.isFirebender()) {
            tickFire(mc, api, room, world);
            return;
        }
        if (ClientBending.isAirbender()) {
            tickAir(mc, api, room, world);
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
        if (tickLightning(mc, api, room, world, head)) {           // channelling lightning: no other fire moves
            stopRedirect();
            return;
        }
        if (tickRedirect(api, room, head)) return;                 // standing ready to catch lightning
        FireGestureRecognizer.Sample main = fireSample(room, InteractionHand.MAIN_HAND, head);
        FireGestureRecognizer.Sample off = fireSample(room, InteractionHand.OFF_HAND, head);
        for (FireGestureRecognizer.Event e : FIRE.tick(main, off)) {
            InteractionHand hand = e.hand() == FireGestureRecognizer.Hand.MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            VRBodyPartData h = world.getHand(hand);
            switch (e.type()) {
                case BLAST -> ClientBending.send(Action.FIRE_BLAST, hand, h.getPos(), roomToWorld(room, world, toVec3(e.direction())), Vec3.ZERO);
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

    /** Lightning goes first. Returns true while a lightning sequence is in progress. */
    private static boolean tickLightning(Minecraft mc, VRClientAPI api, VRPose room, VRPose world, Vec head) {
        int charge = dev.minebending.fire.FireBending.lightningChargeTicks(mc.level);
        LIGHTNING.settings().chargeTicks = charge;
        LIGHTNING.settings().minTurn = charge < dev.minebending.fire.FireBending.LIGHTNING_CHARGE ? Math.PI : 2 * Math.PI;
        LIGHTNING.settings().storm = mc.level.isThundering();
        LightningGestureRecognizer.Sample sample = lightningSample(room, head);
        for (LightningGestureRecognizer.Event e : LIGHTNING.tick(sample)) {
            InteractionHand hand = e.hand() == LightningGestureRecognizer.Hand.MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            VRBodyPartData h = world.getHand(hand);
            switch (e.type()) {
                case GATHER_START -> {
                    stopFireMoves();
                    ClientBending.send(Action.LIGHTNING_CHARGE, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                    bothHaptic(api, 0.05f);
                }
                case CHARGED -> bothHaptic(api, 0.2f);
                case COCKED -> api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.1f);
                case STRIKE -> {
                    ClientBending.send(Action.LIGHTNING_STRIKE, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.4f);
                    FIRE.reset();
                }
                case FIZZLE, OVERLOAD -> {
                    ClientBending.send(Action.LIGHTNING_CANCEL, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                    if (e.type() == LightningGestureRecognizer.Type.OVERLOAD) bothHaptic(api, 0.5f);
                    FIRE.reset();
                }
                case RAISED -> api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.15f);
                case CALL_DOWN -> {
                    ClientBending.send(Action.LIGHTNING_CALL_DOWN, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.5f);
                    FIRE.reset();
                }
                case BURST -> {
                    ClientBending.send(Action.LIGHTNING_BURST, hand, h.getPos(), h.getDir(), Vec3.ZERO);
                    bothHaptic(api, 0.35f);
                    FIRE.reset();
                }
            }
        }
        return LIGHTNING.stage() != LightningGestureRecognizer.Stage.IDLE;
    }

    private static LightningGestureRecognizer.Sample lightningSample(VRPose room, Vec head) {
        VRBodyPartData rm = room.getHand(InteractionHand.MAIN_HAND), ro = room.getHand(InteractionHand.OFF_HAND);
        return new LightningGestureRecognizer.Sample(
                GRIP.getOrDefault(InteractionHand.MAIN_HAND, false), toVec(rm.getPos()), toVec(rm.getDir()),
                GRIP.getOrDefault(InteractionHand.OFF_HAND, false), toVec(ro.getPos()), toVec(ro.getDir()),
                head, toVec(room.getHead().getDir()));
    }

    /**
     * Redirection stance (only while no flame/jets run, so holding the other grip during a flamethrower never turns
     * into it). Returns true while the stance holds: no other fire moves meanwhile.
     */
    private static boolean tickRedirect(VRClientAPI api, VRPose room, Vec head) {
        if (REDIRECT.active() == null && (FIRE.flameHand() != null || FIRE.jetsActive())) {
            REDIRECT.reset();
            return false;
        }
        for (dev.minebending.gesture.RedirectStanceRecognizer.Event e : REDIRECT.tick(lightningSample(room, head))) {
            InteractionHand hand = e.hand() == LightningGestureRecognizer.Hand.MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            if (e.type() == dev.minebending.gesture.RedirectStanceRecognizer.Type.STANCE_START) {
                FIRE.reset();                       // forget half-done punches
                ClientBending.send(Action.REDIRECT_START, hand, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
                api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.08f);
            } else {
                ClientBending.send(Action.REDIRECT_STOP, hand, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
            }
        }
        return REDIRECT.active() != null;
    }

    private static void stopRedirect() {
        if (!REDIRECT.reset().isEmpty()) {
            ClientBending.send(Action.REDIRECT_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        }
    }

    /** The local player's fingertip in the world right now (render pose: smooth, no tick lag), or null if VR is off. */
    private static @org.jspecify.annotations.Nullable Vec3 renderFingertip(net.minecraft.world.entity.player.Player player, InteractionHand hand) {
        VRClientAPI api = VRClientAPI.instance();
        if (!api.isVRActive()) return null;
        VRPose pose = api.getWorldRenderPose();
        if (pose == null) return null;
        VRBodyPartData h = pose.getHand(hand);
        return h == null ? null : h.getPos().add(h.getDir().scale(0.09));
    }

    private static void bothHaptic(VRClientAPI api, float seconds) {
        api.triggerHapticPulse(VRBodyPart.fromInteractionHand(InteractionHand.MAIN_HAND), seconds);
        api.triggerHapticPulse(VRBodyPart.fromInteractionHand(InteractionHand.OFF_HAND), seconds);
    }

    /** End flame/jets (lightning needs both hands). */
    private static void stopFireMoves() {
        for (FireGestureRecognizer.Event e : FIRE.reset()) {
            Action a = e.type() == FireGestureRecognizer.Type.JETS_STOP ? Action.JETS_STOP : Action.FLAME_STOP;
            ClientBending.send(a, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        }
    }

    private static FireGestureRecognizer.Sample fireSample(VRPose room, InteractionHand hand, Vec head) {
        VRBodyPartData r = room.getHand(hand);
        return new FireGestureRecognizer.Sample(GRIP.getOrDefault(hand, false), toVec(r.getPos()), toVec(r.getDir()), head);
    }

    private static void stopFire() {
        stopRedirect();
        if (!LIGHTNING.reset().isEmpty()) {
            ClientBending.send(Action.LIGHTNING_CANCEL, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        }
        for (FireGestureRecognizer.Event e : FIRE.reset()) {
            Action a = e.type() == FireGestureRecognizer.Type.JETS_STOP ? Action.JETS_STOP : Action.FLAME_STOP;
            ClientBending.send(a, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
        }
    }

    // ------------------------------------------------------------------------------------------------- air
    private static void tickAir(Minecraft mc, VRClientAPI api, VRPose room, VRPose world) {
        Vec head = toVec(room.getHead().getPos());
        Vec look = toVec(room.getHead().getDir());
        AirGestureRecognizer.Sample main = airSample(room, InteractionHand.MAIN_HAND, head, look);
        AirGestureRecognizer.Sample off = airSample(room, InteractionHand.OFF_HAND, head, look);
        for (AirGestureRecognizer.Event e : AIR.tick(main, off)) {
            InteractionHand hand = e.hand() == AirGestureRecognizer.Hand.MAIN ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
            VRBodyPartData h = world.getHand(hand);
            Vec3 headPos = world.getHead().getPos();
            Vec3 worldDir = roomToWorld(room, world, toVec3(e.direction()));
            switch (e.type()) {
                case BLAST -> ClientBending.send(Action.AIR_BLAST, hand, h.getPos(), worldDir, Vec3.ZERO);
                case JUMP -> {
                    ClientBending.send(Action.AIR_JUMP, hand, headPos, worldDir, Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(InteractionHand.OFF_HAND), 0.1f);
                }
                case SHIELD_START -> ClientBending.send(Action.SHIELD_START, hand, headPos, worldDir, Vec3.ZERO);
                case SHIELD_STOP -> ClientBending.send(Action.SHIELD_STOP, hand, headPos, worldDir, Vec3.ZERO);
                case TORNADO -> {
                    ClientBending.send(Action.TORNADO, hand, headPos, worldDir, Vec3.ZERO);
                    api.triggerHapticPulse(VRBodyPart.fromInteractionHand(InteractionHand.OFF_HAND), 0.1f);
                }
                case TORNADO_STOP -> ClientBending.send(Action.TORNADO_STOP, hand, headPos, worldDir, Vec3.ZERO);
            }
            api.triggerHapticPulse(VRBodyPart.fromInteractionHand(hand), 0.05f);
        }
        // stirring up a tornado: the hands feel the wind gathering
        double stir = AIR.tornadoProgress();
        if (stir > 0 && !AIR.tornadoActive() && mc.player != null && mc.player.tickCount % 4 == 0) {
            bothHaptic(api, (float) (0.01 + 0.03 * stir));
        }
        // wisps of air swirl around a gripping hand: air is ready
        if (mc.level != null) {
            for (InteractionHand hand : InteractionHand.values()) {
                if (GRIP.getOrDefault(hand, false)) AirFx.palm(mc.level, world.getHand(hand).getPos());
            }
        }
    }

    private static AirGestureRecognizer.Sample airSample(VRPose room, InteractionHand hand, Vec head, Vec look) {
        VRBodyPartData r = room.getHand(hand);
        return new AirGestureRecognizer.Sample(GRIP.getOrDefault(hand, false), toVec(r.getPos()), head, look);
    }

    /**
     * Room space and world space differ by a turn about the vertical axis (snap/smooth turning). Rotate a room-space
     * direction into the world by the yaw difference between the head's room and world directions.
     */
    private static Vec3 roomToWorld(VRPose room, VRPose world, Vec3 v) {
        Vec3 r = room.getHead().getDir(), w = world.getHead().getDir();
        if (r.x * r.x + r.z * r.z < 0.01 || w.x * w.x + w.z * w.z < 0.01) {     // looking straight up/down: use the hand
            r = room.getHand(InteractionHand.MAIN_HAND).getDir();
            w = world.getHand(InteractionHand.MAIN_HAND).getDir();
        }
        double a = Math.atan2(w.x, w.z) - Math.atan2(r.x, r.z);
        double cos = Math.cos(a), sin = Math.sin(a);
        return new Vec3(v.x * cos + v.z * sin, v.y, -v.x * sin + v.z * cos);
    }

    private static void stopAir() {
        for (AirGestureRecognizer.Event e : AIR.reset()) {
            if (e.type() == AirGestureRecognizer.Type.SHIELD_STOP) {
                ClientBending.send(Action.SHIELD_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
            } else if (e.type() == AirGestureRecognizer.Type.TORNADO_STOP) {
                ClientBending.send(Action.TORNADO_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
            }
        }
    }

    // ---------------------------------------------------------------------------------------------- glider
    /** Glider gestures (anyone holding the glider staff, any element): spread arms to open, arms in to close. */
    private static void tickGlider(Minecraft mc, VRClientAPI api, VRPose room, VRPose world) {
        LocalPlayer p = mc.player;
        if (p == null) return;
        boolean holding = dev.minebending.air.Glider.holdsGlider(p);
        GliderGestureRecognizer.Sample s = new GliderGestureRecognizer.Sample(holding, ClientGlider.airborne(p), p.isFallFlying(),
                toVec(room.getHand(InteractionHand.MAIN_HAND).getPos()), toVec(room.getHand(InteractionHand.OFF_HAND).getPos()),
                toVec(room.getHead().getPos()), toVec(room.getHead().getDir()));
        for (GliderGestureRecognizer.Event e : GLIDER.tick(s)) {
            switch (e.type()) {
                case OPEN -> ClientGlider.open(p);
                case CLOSE -> ClientGlider.close(p);
                case BOOST -> {
                    if (!ClientBending.isAirbender()) continue;
                    ClientGlider.boost(p, world.getHead().getDir());
                }
            }
            bothHaptic(api, 0.05f);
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
                case SHIELD_START -> ClientBending.send(Action.WATER_SHIELD_START, hand, head.getPos(), head.getDir(), Vec3.ZERO);
                case SHIELD_STOP -> ClientBending.send(Action.WATER_SHIELD_STOP, hand, head.getPos(), head.getDir(), Vec3.ZERO);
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
                ClientBending.send(Action.WATER_SHIELD_STOP, InteractionHand.MAIN_HAND, Vec3.ZERO, new Vec3(0, 0, 1), Vec3.ZERO);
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
