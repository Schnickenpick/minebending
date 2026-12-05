package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.minebending.gesture.LightningGestureRecognizer.Hand;
import dev.minebending.gesture.LightningGestureRecognizer.Sample;
import dev.minebending.gesture.RedirectStanceRecognizer.Event;
import dev.minebending.gesture.RedirectStanceRecognizer.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Redirection stance at 20 ticks/s. Player faces -z, head at (0, 1.7, 0). */
class RedirectStanceRecognizerTest {
    private static final Vec HEAD = new Vec(0, 1.7, 0);
    private static final Vec FWD = new Vec(0, 0, -1);
    private static final Vec CATCH_MAIN = new Vec(0.15, 1.45, -0.55);     // arm out in front, shoulder height
    private static final Vec LOW_OFF = new Vec(-0.3, 1.0, -0.05);         // down by the hip, a bit to the side

    private RedirectStanceRecognizer rec;
    private final List<Event> events = new ArrayList<>();
    private Vec main, off, mainDir, offDir;
    private boolean mainGrip, offGrip;

    @BeforeEach
    void setUp() {
        rec = new RedirectStanceRecognizer();
        events.clear();
        main = CATCH_MAIN;
        off = LOW_OFF;
        mainDir = FWD;
        offDir = new Vec(0, -1, 0);
        mainGrip = offGrip = true;
    }

    private void step() { events.addAll(rec.tick(new Sample(mainGrip, main, mainDir, offGrip, off, offDir, HEAD, FWD))); }

    private void idle(int n) { for (int i = 0; i < n; i++) step(); }

    private List<Type> types() { return events.stream().map(Event::type).toList(); }

    @Test
    void stanceStartsWithTheCatchingHand() {
        idle(6);
        assertEquals(List.of(Type.STANCE_START), types());
        assertEquals(Hand.MAIN, events.get(0).hand());
        assertEquals(Hand.MAIN, rec.active());
    }

    @Test
    void offHandCanCatch() {
        main = new Vec(0.3, 1.0, -0.05);
        off = new Vec(-0.15, 1.45, -0.55);
        mainDir = new Vec(0, -1, 0);
        offDir = FWD;
        idle(6);
        assertEquals(List.of(Type.STANCE_START), types());
        assertEquals(Hand.OFF, events.get(0).hand());
    }

    @Test
    void releasingAGripEndsTheStance() {
        idle(6);
        offGrip = false;
        step();
        assertEquals(List.of(Type.STANCE_START, Type.STANCE_STOP), types());
        assertNull(rec.active());
    }

    @Test
    void briefWobbleIsTolerated() {
        idle(6);
        main = new Vec(0.15, 1.45, -0.2);        // pulled in for a moment
        idle(3);
        main = CATCH_MAIN;
        idle(5);
        assertEquals(List.of(Type.STANCE_START), types());
    }

    @Test
    void pullingTheArmInEndsTheStance() {
        idle(6);
        main = new Vec(0.15, 1.45, -0.2);
        idle(6);
        assertEquals(List.of(Type.STANCE_START, Type.STANCE_STOP), types());
    }

    @Test
    void needsToBeHeldStill() {
        for (int i = 0; i < 12; i++) {           // waving the catching hand around
            main = CATCH_MAIN.add(new Vec(i % 2 == 0 ? 0.1 : -0.1, 0, 0));
            step();
        }
        assertEquals(List.of(), types());
    }

    // ----------------------------------------------------------------------------- no cross-triggering
    @Test
    void oneGripIsTheFlamethrowerNotTheStance() {
        offGrip = false;
        idle(12);
        assertEquals(List.of(), types());
    }

    @Test
    void jetsPoseIsNotTheStance() {
        mainDir = offDir = new Vec(0, -1, 0);    // both hands pointing at the ground
        idle(12);
        assertEquals(List.of(), types());
    }

    @Test
    void lightningGatherPoseIsNotTheStance() {
        main = new Vec(0.05, 1.15, -0.3);
        off = new Vec(-0.05, 1.15, -0.3);
        idle(12);
        assertEquals(List.of(), types());
    }

    @Test
    void bothArmsOutIsNotTheStance() {
        off = new Vec(-0.15, 1.45, -0.55);       // both in front (air shield-like spread / flamethrower with both)
        idle(12);
        assertEquals(List.of(), types());
    }

    @Test
    void resetReportsStop() {
        idle(6);
        assertEquals(List.of(Type.STANCE_STOP), rec.reset().stream().map(Event::type).toList());
        assertNull(rec.active());
    }
}
