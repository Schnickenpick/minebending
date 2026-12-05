package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minebending.gesture.GestureEvent.Hand;
import dev.minebending.gesture.GestureEvent.Type;
import dev.minebending.gesture.GestureRecognizer.Sample;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Simulates VR hand motion at 20 ticks/s. Positions are meters; a hand at rest sits at hip height (1.0 m) in front
 * of the body. Speeds are typical for real arm motion: calm pull ~1 m/s, sharp flick ~3-4 m/s, punch ~4-6 m/s.
 */
class GestureRecognizerTest {
    private static final double DT = GestureRecognizer.TICK_SECONDS;

    private GestureRecognizer rec;
    private final List<GestureEvent> events = new ArrayList<>();

    /** Mutable per-hand simulation state. */
    private static final class SimHand {
        Vec pos;
        boolean grip, holding, aiming;

        SimHand(double x) { pos = new Vec(x, 1.0, 0.4); }

        Sample sample() { return new Sample(grip, pos, pos.add(new Vec(100, 64, 100)), holding, aiming); }
    }

    private SimHand main, off;

    @BeforeEach
    void setUp() {
        rec = new GestureRecognizer();
        events.clear();
        main = new SimHand(0.25);
        off = new SimHand(-0.25);
    }

    private void step() { events.addAll(rec.tick(main.sample(), off.sample())); }

    private void idle(int ticks) { for (int i = 0; i < ticks; i++) step(); }

    /** Move hand(s) with constant velocity (m/s) for some ticks. */
    private void move(int ticks, Vec vMain, Vec vOff) {
        for (int i = 0; i < ticks; i++) {
            main.pos = main.pos.add(vMain.scale(DT));
            off.pos = off.pos.add(vOff.scale(DT));
            step();
        }
    }

    private void moveMain(int ticks, Vec v) { move(ticks, v, Vec.ZERO); }

    private List<Type> types() { return events.stream().map(GestureEvent::type).toList(); }

    // ---------------------------------------------------------------------------------------------- LIFT
    @Test
    void calmPullWhileAimingLifts() {
        main.aiming = true;
        main.grip = true;
        idle(3);
        moveMain(8, new Vec(0, 1.0, 0));          // 0.4 m up at 1 m/s
        idle(3);
        assertEquals(List.of(Type.LIFT), types());
        assertEquals(Hand.MAIN, events.get(0).hand());
    }

    @Test
    void calmPullWithoutAimingDoesNothing() {
        main.grip = true;
        idle(3);
        moveMain(8, new Vec(0, 1.0, 0));
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void pullWithoutGripDoesNothing() {
        main.aiming = true;
        idle(3);
        moveMain(8, new Vec(0, 1.0, 0));
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void tinyTwitchDoesNothing() {
        main.aiming = true;
        main.grip = true;
        idle(2);
        moveMain(1, new Vec(0, 1.5, 0));          // 7.5 cm, below minStrokeHeight
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void onlyOneGesturePerGripPress() {
        main.aiming = true;
        main.grip = true;
        idle(2);
        moveMain(8, new Vec(0, 1.0, 0));
        idle(3);
        moveMain(8, new Vec(0, 1.0, 0));          // second pull without re-pressing
        idle(3);
        assertEquals(List.of(Type.LIFT), types());

        main.grip = false;                        // re-press -> works again
        idle(1);
        main.grip = true;
        idle(1);
        moveMain(8, new Vec(0, 1.0, 0));
        idle(3);
        assertEquals(List.of(Type.LIFT, Type.LIFT), types());
    }

    // -------------------------------------------------------------------------------------------- PILLAR
    @Test
    void sharpFlickMakesPillarNotLift() {
        main.aiming = true;                       // even when aiming at a block, a flick is a pillar
        main.grip = true;
        idle(3);
        moveMain(2, new Vec(0, 1.5, 0));          // accelerate
        moveMain(3, new Vec(0, 3.5, 0));          // flick
        idle(3);
        assertEquals(List.of(Type.PILLAR), types());
    }

    @Test
    void walkingDoesNotAffectDetection() {
        // world position moves fast (player sprinting/jumping), room position doesn't -> nothing
        main.grip = true;
        main.aiming = true;
        for (int i = 0; i < 20; i++) {
            Vec world = main.pos.add(new Vec(i * 0.28, Math.sin(i) * 0.5, 0));
            events.addAll(rec.tick(new Sample(true, main.pos, world, false, true), off.sample()));
        }
        assertEquals(List.of(), types());
    }

    // ---------------------------------------------------------------------------------------------- WALL
    @Test
    void bothHandsSweepUpMakesWall() {
        main.grip = off.grip = true;
        idle(3);
        move(8, new Vec(0, 1.6, 0), new Vec(0, 1.5, 0));
        idle(4);
        assertEquals(List.of(Type.WALL), types());
    }

    @Test
    void wallToleratesSlightlyOffsetHands() {
        main.grip = off.grip = true;
        idle(3);
        move(3, new Vec(0, 1.6, 0), Vec.ZERO);    // main starts first
        move(5, new Vec(0, 1.6, 0), new Vec(0, 1.6, 0));
        move(3, Vec.ZERO, new Vec(0, 1.6, 0));    // off finishes later
        idle(4);
        assertEquals(List.of(Type.WALL), types());
    }

    @Test
    void oneHandSweepingWhileOtherJustHoldsGripDoesNotPillar() {
        main.grip = off.grip = true;
        idle(3);
        moveMain(5, new Vec(0, 3.5, 0));          // a pillar-speed flick, but the other grip is held
        idle(10);
        assertEquals(List.of(), types());
    }

    // ------------------------------------------------------------------------------------- THROW / DROP
    @Test
    void punchWhileHoldingThrowsForward() {
        main.grip = true;
        main.holding = true;
        idle(5);
        moveMain(1, new Vec(0, 0, 2.0));
        moveMain(3, new Vec(0.2, 0.3, 5.0));      // punch forward (+z)
        assertEquals(List.of(Type.THROW), types());
        Vec v = events.get(0).velocity();
        assertTrue(v.z() > 4.0, "throw goes forward fast: " + v);
        assertTrue(Math.abs(v.x()) < 1.0 && Math.abs(v.y()) < 1.0, "throw keeps the punch direction: " + v);
    }

    @Test
    void releasingWhileSwingingThrows() {
        main.grip = true;
        main.holding = true;
        idle(5);
        moveMain(1, new Vec(0, 1.0, 1.0));
        moveMain(1, new Vec(0, 1.5, 1.2));        // 1.9 m/s: fast enough to throw on release, below punch speed
        main.grip = false;
        moveMain(1, new Vec(0, 0.5, 0.5));        // release tick (hand already slowing down)
        assertEquals(List.of(Type.THROW), types());
        assertTrue(events.get(0).velocity().length() >= 1.5);
    }

    @Test
    void releasingCalmlyDrops() {
        main.grip = true;
        main.holding = true;
        idle(5);
        moveMain(4, new Vec(0, 0, 0.4));
        main.grip = false;
        step();
        assertEquals(List.of(Type.DROP), types());
    }

    @Test
    void trackingGlitchSingleTickDoesNotThrow() {
        main.grip = true;
        main.holding = true;
        idle(5);
        main.pos = main.pos.add(new Vec(0, 0, 0.5));   // one-tick 10 m/s jump (tracking glitch)
        step();
        idle(3);
        assertEquals(List.of(), types());
    }

    @Test
    void handsAreIndependent() {
        off.grip = true;
        off.holding = true;
        main.aiming = true;
        main.grip = true;
        idle(3);
        move(8, new Vec(0, 1.0, 0), Vec.ZERO);    // main lifts while off keeps holding a block
        idle(3);
        // off grip is held, but off is holding a block, so main's one-hand pull still counts as a LIFT
        assertEquals(List.of(Type.LIFT), types());
        assertEquals(Hand.MAIN, events.get(0).hand());
    }
}
