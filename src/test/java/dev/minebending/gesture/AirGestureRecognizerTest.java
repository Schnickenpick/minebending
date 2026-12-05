package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minebending.gesture.AirGestureRecognizer.Event;
import dev.minebending.gesture.AirGestureRecognizer.Hand;
import dev.minebending.gesture.AirGestureRecognizer.Sample;
import dev.minebending.gesture.AirGestureRecognizer.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Simulated VR motion at 20 ticks/s, room space in meters. The player faces -z, head at 1.7 m; a relaxed hand rests
 * at chest height close to the body.
 */
class AirGestureRecognizerTest {
    private static final double DT = AirGestureRecognizer.TICK_SECONDS;
    private static final Vec FORWARD = new Vec(0, 0, -1);

    private AirGestureRecognizer rec;
    private final List<Event> events = new ArrayList<>();
    private Vec head = new Vec(0, 1.7, 0);

    private final class SimHand {
        Vec pos;
        boolean grip;

        SimHand(double x) { pos = new Vec(x, 1.25, -0.2); }

        Sample sample() { return new Sample(grip, pos, head, FORWARD); }
    }

    private SimHand main, off;

    @BeforeEach
    void setUp() {
        rec = new AirGestureRecognizer();
        events.clear();
        head = new Vec(0, 1.7, 0);
        main = new SimHand(0.2);
        off = new SimHand(-0.2);
        idle(5);
    }

    private void step() { events.addAll(rec.tick(main.sample(), off.sample())); }

    private void idle(int ticks) { for (int i = 0; i < ticks; i++) step(); }

    /** Move a hand with constant velocity (m/s) for some ticks. */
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

    /** Arms spread wide to the sides (placed without grip, so placing them is not a gesture). */
    private void spreadArms() {
        main.pos = new Vec(0.65, 1.4, -0.15);
        off.pos = new Vec(-0.65, 1.4, -0.15);
        idle(2);
    }

    private long count(Type t) { return events.stream().filter(e -> e.type() == t).count(); }

    private List<Type> types() { return events.stream().map(Event::type).toList(); }

    // ------------------------------------------------------------------------------------------------ blast
    @Test
    void shoveShootsBlast() {
        main.grip = true;
        move(main, new Vec(0, 0, -4), 4);
        assertEquals(List.of(Type.BLAST), types());
        assertEquals(Hand.MAIN, events.get(0).hand());
        assertTrue(events.get(0).direction().z() < -0.9);
    }

    @Test
    void shoveWithoutGripDoesNothing() {
        move(main, new Vec(0, 0, -4), 4);
        assertEquals(List.of(), types());
    }

    @Test
    void oneLongShoveIsOneBlast() {
        main.grip = true;
        move(main, new Vec(0, 0, -5), 8);
        assertEquals(1, count(Type.BLAST));
    }

    @Test
    void alternatingShovesBothBlast() {
        main.grip = off.grip = true;
        for (int i = 0; i < 3; i++) {
            move(main, new Vec(0, 0, -4), 3);
            move(main, new Vec(0, 0, 2), 6);         // pull back (against the look direction: no blast)
            idle(1);
            move(off, new Vec(0, 0, -4), 3);
            move(off, new Vec(0, 0, 2), 6);
            idle(1);
        }
        assertEquals(6, count(Type.BLAST));
        assertEquals(3, events.stream().filter(e -> e.hand() == Hand.OFF).count());
    }

    @Test
    void sidewaysSwipeIsNotABlast() {
        main.grip = true;
        move(main, new Vec(4.5, 0, 0), 4);
        assertEquals(List.of(), types());
    }

    @Test
    void raisingHandFastIsNotABlast() {
        main.grip = true;
        move(main, new Vec(0, 4, -1), 4);            // mostly upward
        assertEquals(List.of(), types());
    }

    @Test
    void trackingGlitchIsNotABlast() {
        main.grip = true;
        main.pos = main.pos.add(new Vec(0, 0, -0.5));   // one-tick teleport (10 m/s)
        step();
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void walkingWithGripsHeldDoesNothing() {
        main.grip = off.grip = true;
        Vec walk = new Vec(0.3, 0, -1.4);             // brisk walk across the room
        for (int i = 0; i < 40; i++) {
            head = head.add(walk.scale(DT));
            main.pos = main.pos.add(walk.scale(DT));
            off.pos = off.pos.add(walk.scale(DT));
            step();
        }
        assertEquals(List.of(), types());
    }

    // ------------------------------------------------------------------------------------------------- jump
    @Test
    void pushingBothHandsDownIsJump() {
        main.pos = new Vec(0.25, 1.45, -0.25);
        off.pos = new Vec(-0.25, 1.45, -0.25);
        idle(3);
        main.grip = off.grip = true;
        moveBoth(new Vec(0, -3, 0), 4);               // 0.6 m push down
        idle(2);
        assertEquals(List.of(Type.JUMP), types());
        assertTrue(events.get(0).direction().z() < -0.9, "jumps the way you look");
    }

    @Test
    void oneHandDownIsNotJump() {
        main.grip = off.grip = true;
        move(main, new Vec(0, -3, 0), 4);
        idle(2);
        assertEquals(List.of(), types());
    }

    @Test
    void slowLoweringIsNotJump() {
        main.grip = off.grip = true;
        moveBoth(new Vec(0, -1, 0), 10);
        idle(2);
        assertEquals(List.of(), types());
    }

    @Test
    void jumpWithoutGripsDoesNothing() {
        moveBoth(new Vec(0, -3, 0), 4);
        assertEquals(List.of(), types());
    }

    @Test
    void twoSeparateJumps() {
        main.grip = off.grip = true;
        moveBoth(new Vec(0, -3, 0), 4);
        moveBoth(new Vec(0, 1.5, 0), 8);              // bring the hands back up calmly
        idle(6);
        moveBoth(new Vec(0, -3, 0), 4);
        assertEquals(List.of(Type.JUMP, Type.JUMP), types());
    }

    // ----------------------------------------------------------------------------------------------- shield
    @Test
    void spreadArmsStartShield_releaseStops() {
        spreadArms();
        main.grip = off.grip = true;
        idle(7);
        assertEquals(List.of(Type.SHIELD_START), types());
        off.grip = false;
        step();
        assertEquals(List.of(Type.SHIELD_START, Type.SHIELD_STOP), types());
    }

    @Test
    void oneArmOutIsNotShield() {
        main.pos = new Vec(0.95, 1.4, -0.15);         // only the right arm out to the side
        idle(2);
        main.grip = off.grip = true;
        idle(20);
        assertEquals(List.of(), types());
    }

    @Test
    void handsCloseTogetherIsNotShield() {
        main.grip = off.grip = true;
        idle(20);
        assertEquals(List.of(), types());
    }

    @Test
    void bringingHandsTogetherStopsShield() {
        spreadArms();
        main.grip = off.grip = true;
        idle(7);
        move(main, new Vec(-3, 0, 0), 7);             // right hand sweeps in to the left hand
        idle(4);
        assertEquals(List.of(Type.SHIELD_START, Type.SHIELD_STOP), types());
    }

    @Test
    void shieldSurvivesSmallWobble() {
        spreadArms();
        main.grip = off.grip = true;
        idle(7);
        move(main, new Vec(-0.5, 0.4, -0.3), 10);     // drifting a little while holding the shield
        assertEquals(List.of(Type.SHIELD_START), types());
        assertTrue(rec.shieldActive());
    }

    @Test
    void noBlastWhileShielding() {
        spreadArms();
        main.grip = off.grip = true;
        idle(7);
        move(main, new Vec(0, 0, -4), 3);
        assertEquals(List.of(Type.SHIELD_START), types());
    }

    // ---------------------------------------------------------------------------------------------- tornado
    @Test
    void sweepingBothHandsSidewaysIsTornado() {
        main.pos = new Vec(0.6, 1.3, -0.35);
        off.pos = new Vec(0.2, 1.3, -0.35);
        idle(2);
        main.grip = off.grip = true;
        moveBoth(new Vec(-3.5, 0, 0.3), 6);           // big swipe from right to left
        idle(2);
        assertEquals(List.of(Type.TORNADO), types());
        assertTrue(events.get(0).direction().z() < -0.9, "tornado goes where you look");
    }

    @Test
    void oneHandSweepIsNotTornado() {
        main.grip = off.grip = true;
        move(main, new Vec(-3.5, 0, 0), 6);
        assertEquals(List.of(), types());
    }

    @Test
    void slowSweepIsNotTornado() {
        main.grip = off.grip = true;
        moveBoth(new Vec(-1.2, 0, 0), 12);
        assertEquals(List.of(), types());
    }

    @Test
    void handsSweepingApartIsNotTornado() {
        main.grip = off.grip = true;
        for (int i = 0; i < 5; i++) {
            main.pos = main.pos.add(new Vec(3.5, 0, 0).scale(DT));
            off.pos = off.pos.add(new Vec(-3.5, 0, 0).scale(DT));
            step();
        }
        assertEquals(0, count(Type.TORNADO));
    }

    @Test
    void twoHandShoveForwardIsTwoBlastsNotTornado() {
        main.grip = off.grip = true;
        moveBoth(new Vec(0, 0, -4), 3);
        assertEquals(List.of(Type.BLAST, Type.BLAST), types());
    }

    @Test
    void sweepWhileShieldingStopsShieldAndCastsTornado() {
        spreadArms();
        main.grip = off.grip = true;
        idle(7);
        moveBoth(new Vec(-3.5, 0, 0), 4);
        assertEquals(List.of(Type.SHIELD_START, Type.SHIELD_STOP, Type.TORNADO), types());
    }

    @Test
    void trackingGlitchOnBothHandsIsNothing() {
        main.grip = off.grip = true;
        main.pos = main.pos.add(new Vec(-0.5, 0, 0));
        off.pos = off.pos.add(new Vec(-0.5, 0, 0));
        step();
        main.pos = main.pos.add(new Vec(0, -0.5, 0));
        off.pos = off.pos.add(new Vec(0, -0.5, 0));
        step();
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void resetStopsShield() {
        spreadArms();
        main.grip = off.grip = true;
        idle(7);
        List<Event> stops = rec.reset();
        assertEquals(List.of(Type.SHIELD_STOP), stops.stream().map(Event::type).toList());
    }
}
