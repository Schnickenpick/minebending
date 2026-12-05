package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minebending.gesture.WaterGestureRecognizer.Event;
import dev.minebending.gesture.WaterGestureRecognizer.Hand;
import dev.minebending.gesture.WaterGestureRecognizer.Sample;
import dev.minebending.gesture.WaterGestureRecognizer.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Simulated VR motion at 20 ticks/s. The player faces -z; relaxed hands rest at chest height in front of the body.
 * World positions = room positions + the player's world offset (which moves when the player walks with the stick).
 */
class WaterGestureRecognizerTest {
    private static final double DT = WaterGestureRecognizer.TICK_SECONDS;

    private WaterGestureRecognizer rec;
    private final List<Event> events = new ArrayList<>();
    private Vec worldOffset = new Vec(100, 64, 100);

    private final class SimHand {
        Vec pos;
        boolean grip, holding, aiming;

        SimHand(double x) { pos = new Vec(x, 1.25, -0.25); }

        Sample sample() { return new Sample(grip, pos, pos.add(worldOffset), holding, aiming); }
    }

    private SimHand main, off;

    @BeforeEach
    void setUp() {
        rec = new WaterGestureRecognizer();
        events.clear();
        main = new SimHand(0.2);
        off = new SimHand(-0.2);
        idle(5);
    }

    private void step() { events.addAll(rec.tick(main.sample(), off.sample())); }

    private void idle(int ticks) { for (int i = 0; i < ticks; i++) step(); }

    private void move(SimHand h, Vec velocity, int ticks) {
        for (int i = 0; i < ticks; i++) {
            h.pos = h.pos.add(velocity.scale(DT));
            step();
        }
    }

    private void moveBoth(Vec velocity, int ticks) {
        for (int i = 0; i < ticks; i++) {
            main.pos = main.pos.add(velocity.scale(DT));
            off.pos = off.pos.add(velocity.scale(DT));
            step();
        }
    }

    /** Put both hands somewhere (grips released, so the jump is no gesture), then grip both. */
    private void placeAndGrip(Vec mainPos, Vec offPos) {
        main.grip = off.grip = false;
        main.pos = mainPos;
        off.pos = offPos;
        idle(3);
        main.grip = off.grip = true;
        step();
    }

    private long count(Type t) { return events.stream().filter(e -> e.type() == t).count(); }

    private List<Type> types() { return events.stream().map(Event::type).toList(); }

    // ------------------------------------------------------------------------------------------------- draw
    @Test
    void calmPullWhileAimingAtWaterDraws() {
        main.aiming = true;
        main.grip = true;
        step();
        move(main, new Vec(0, 1.2, 0), 5);           // 0.3 m calm pull up
        idle(2);
        assertEquals(List.of(Type.DRAW), types());
        assertEquals(Hand.MAIN, events.get(0).hand());
    }

    @Test
    void pullWithoutWaterDoesNothing() {
        main.grip = true;
        step();
        move(main, new Vec(0, 1.2, 0), 5);
        idle(2);
        assertEquals(List.of(), types());
    }

    @Test
    void pullWithoutGripDoesNothing() {
        main.aiming = true;
        move(main, new Vec(0, 1.2, 0), 5);
        idle(2);
        assertEquals(List.of(), types());
    }

    @Test
    void bothEmptyHandsPullingIsNotADraw() {
        main.aiming = off.aiming = true;
        main.grip = off.grip = true;
        step();
        moveBoth(new Vec(0, 1.2, 0), 5);
        idle(2);
        assertEquals(0, count(Type.DRAW));
    }

    @Test
    void secondHandCanDrawWhileFirstHoldsAnOrb() {
        main.grip = true;
        main.holding = true;
        off.aiming = true;
        off.grip = true;
        step();
        move(off, new Vec(0, 1.2, 0), 5);
        idle(2);
        assertEquals(List.of(Type.DRAW), types());
        assertEquals(Hand.OFF, events.get(0).hand());
    }

    @Test
    void trackingGlitchUpIsNotADraw() {
        main.aiming = true;
        main.grip = true;
        step();
        main.pos = main.pos.add(new Vec(0, 0.5, 0));  // one-tick teleport (10 m/s)
        step();
        idle(3);
        assertEquals(0, count(Type.DRAW));
    }

    // ---------------------------------------------------------------------------------------- throw / drop
    @Test
    void punchWithOrbThrows() {
        main.grip = true;
        main.holding = true;
        idle(2);
        move(main, new Vec(0, 0, -4.0), 3);
        assertEquals(List.of(Type.THROW), types());
        assertTrue(events.get(0).vector().z() < -3.0, "throw goes forward");
    }

    @Test
    void orbArrivingRightAfterDrawCanBePunched() {
        main.aiming = true;
        main.grip = true;
        step();
        move(main, new Vec(0, 1.2, 0), 5);
        idle(2);
        main.holding = true;                         // server spawned the orb, client sees it
        idle(2);
        move(main, new Vec(0, 0, -4.0), 3);
        assertEquals(List.of(Type.DRAW, Type.THROW), types());
    }

    @Test
    void swingAndReleaseThrows_calmReleaseDrops() {
        main.grip = true;
        main.holding = true;
        idle(2);
        main.pos = main.pos.add(new Vec(0, 0, -0.09));   // one 1.8 m/s swing tick, then let go
        main.grip = false;
        step();
        assertEquals(List.of(Type.THROW), types());

        events.clear();
        main.grip = true;
        idle(8);                                     // the swing is out of the throw window now
        main.grip = false;
        step();
        assertEquals(List.of(Type.DROP), types());
    }

    @Test
    void oneLongPunchIsOneThrow() {
        main.grip = true;
        main.holding = true;
        idle(2);
        move(main, new Vec(0, 0, -5.0), 6);
        main.grip = false;                           // release right after (orb not yet gone on the client)
        step();
        assertEquals(List.of(Type.THROW), types());
    }

    @Test
    void walkingWithOrbDoesNotThrow() {
        main.grip = true;
        main.holding = true;
        idle(2);
        for (int i = 0; i < 20; i++) {               // sprinting 5.6 m/s with the stick: world moves, room doesn't
            worldOffset = worldOffset.add(new Vec(0, 0, -5.6 * DT));
            step();
        }
        assertEquals(List.of(), types());
    }

    // ------------------------------------------------------------------------------------------------- wave
    @Test
    void bothHandsPushingForwardMakesWave() {
        placeAndGrip(new Vec(0.25, 0.95, -0.1), new Vec(-0.25, 0.95, -0.1));
        moveBoth(new Vec(0, 0.6, -2.6), 4);           // push forward and a bit up, from low
        idle(2);
        assertEquals(List.of(Type.WAVE), types());
        Vec d = events.get(0).vector();
        assertTrue(d.z() < -0.95 && Math.abs(d.y()) < 1e-9, "horizontal wave forward, got " + d);
    }

    @Test
    void oneHandPushIsNotAWave() {
        main.grip = off.grip = true;
        idle(2);
        move(main, new Vec(0, 0, -2.6), 4);
        idle(2);
        assertEquals(0, count(Type.WAVE));
    }

    @Test
    void handsSpreadingApartIsNotAWave() {
        main.grip = off.grip = true;
        idle(2);
        for (int i = 0; i < 4; i++) {
            main.pos = main.pos.add(new Vec(2.6 * DT, 0, 0));
            off.pos = off.pos.add(new Vec(-2.6 * DT, 0, 0));
            step();
        }
        idle(2);
        assertEquals(0, count(Type.WAVE));
    }

    @Test
    void oneLongPushIsOneWave() {
        main.grip = off.grip = true;
        idle(2);
        moveBoth(new Vec(0, 0, -2.6), 10);
        assertEquals(1, count(Type.WAVE));
    }

    @Test
    void walkingInTheRoomWithGripsIsNotAWave() {
        main.grip = off.grip = true;
        idle(2);
        moveBoth(new Vec(0, 0, -1.2), 40);           // physically walking forward, hands carried along
        assertEquals(List.of(), types());
    }

    @Test
    void wavePushWithOrbsThrowsInstead() {
        main.grip = off.grip = true;
        main.holding = off.holding = true;
        idle(2);
        moveBoth(new Vec(0, 0, -3.0), 4);
        assertEquals(0, count(Type.WAVE));
        assertEquals(2, count(Type.THROW));
    }

    // ----------------------------------------------------------------------------------------------- freeze
    @Test
    void slamBothHandsDownFreezes() {
        placeAndGrip(new Vec(0.25, 1.6, -0.25), new Vec(-0.25, 1.6, -0.25));
        moveBoth(new Vec(0, -3.5, 0), 4);
        idle(2);
        assertEquals(List.of(Type.FREEZE), types());
    }

    @Test
    void oneHandSlamIsNotFreeze() {
        placeAndGrip(new Vec(0.25, 1.6, -0.25), off.pos);
        move(main, new Vec(0, -3.5, 0), 4);
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void slowLoweringIsNotFreeze() {
        placeAndGrip(new Vec(0.25, 1.6, -0.25), new Vec(-0.25, 1.6, -0.25));
        moveBoth(new Vec(0, -1.0, 0), 12);
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void trackingGlitchDownIsNotFreeze() {
        placeAndGrip(new Vec(0.25, 1.6, -0.25), new Vec(-0.25, 1.6, -0.25));
        main.pos = main.pos.add(new Vec(0, -0.4, 0));    // both hands jump down for one tick (recenter)
        off.pos = off.pos.add(new Vec(0, -0.4, 0));
        step();
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void raiseThenSlamWhileAimingAtWaterIsOnlyFreeze() {
        main.grip = off.grip = true;
        main.aiming = off.aiming = true;
        idle(2);
        moveBoth(new Vec(0, 1.2, 0), 5);             // wind up (would be a draw with one hand)
        idle(2);
        moveBoth(new Vec(0, -3.5, 0), 4);
        idle(2);
        assertEquals(List.of(Type.FREEZE), types());
    }

    @Test
    void slamIsNotAWave() {
        placeAndGrip(new Vec(0.25, 1.6, -0.25), new Vec(-0.25, 1.6, -0.25));
        moveBoth(new Vec(0, -3.5, -1.2), 4);         // slam slightly forward
        idle(2);
        assertEquals(List.of(Type.FREEZE), types());
    }

    // ----------------------------------------------------------------------------------------------- shield
    @Test
    void handsTogetherStartsShield_apartStops() {
        placeAndGrip(new Vec(0.05, 1.3, -0.3), new Vec(-0.05, 1.3, -0.3));
        idle(7);
        assertEquals(List.of(Type.SHIELD_START), types());
        assertTrue(rec.shieldActive());
        for (int i = 0; i < 6; i++) {
            main.pos = main.pos.add(new Vec(1.5 * DT, 0, 0));
            off.pos = off.pos.add(new Vec(-1.5 * DT, 0, 0));
            step();
        }
        idle(5);
        assertEquals(List.of(Type.SHIELD_START, Type.SHIELD_STOP), types());
    }

    @Test
    void releasingGripStopsShield() {
        placeAndGrip(new Vec(0.05, 1.3, -0.3), new Vec(-0.05, 1.3, -0.3));
        idle(7);
        off.grip = false;
        step();
        assertEquals(List.of(Type.SHIELD_START, Type.SHIELD_STOP), types());
    }

    @Test
    void handsApartDoNotShield() {
        main.grip = off.grip = true;                 // default hands 0.4 m apart
        idle(30);
        assertEquals(List.of(), types());
    }

    @Test
    void shieldSurvivesBriefTrackingWobble() {
        placeAndGrip(new Vec(0.05, 1.3, -0.3), new Vec(-0.05, 1.3, -0.3));
        idle(7);
        Vec keep = main.pos;
        main.pos = main.pos.add(new Vec(0.5, 0, 0));  // 2-tick glitch
        idle(2);
        main.pos = keep;
        idle(5);
        assertEquals(List.of(Type.SHIELD_START), types());
    }

    @Test
    void waveFromShieldStopsShieldFirst() {
        placeAndGrip(new Vec(0.05, 1.1, -0.2), new Vec(-0.05, 1.1, -0.2));
        idle(7);
        moveBoth(new Vec(0, 0, -2.6), 4);
        assertEquals(List.of(Type.SHIELD_START, Type.SHIELD_STOP, Type.WAVE), types());
    }

    @Test
    void resetStopsShield() {
        placeAndGrip(new Vec(0.05, 1.3, -0.3), new Vec(-0.05, 1.3, -0.3));
        idle(7);
        assertEquals(List.of(Type.SHIELD_STOP), rec.reset().stream().map(Event::type).toList());
        assertTrue(!rec.shieldActive());
    }
}
