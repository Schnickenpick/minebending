package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minebending.gesture.FireGestureRecognizer.Event;
import dev.minebending.gesture.FireGestureRecognizer.Hand;
import dev.minebending.gesture.FireGestureRecognizer.Sample;
import dev.minebending.gesture.FireGestureRecognizer.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Simulated VR motion at 20 ticks/s, room space in meters. The player faces -z, head at 1.7 m; a relaxed hand rests
 * at chest height close to the body, pointing forward.
 */
class FireGestureRecognizerTest {
    private static final double DT = FireGestureRecognizer.TICK_SECONDS;
    private static final Vec HEAD = new Vec(0, 1.7, 0);
    private static final Vec FORWARD = new Vec(0, 0, -1);
    private static final Vec DOWN = new Vec(0, -1, 0);

    private FireGestureRecognizer rec;
    private final List<Event> events = new ArrayList<>();

    private static final class SimHand {
        Vec pos, dir = FORWARD;
        boolean grip;

        SimHand(double x) { pos = new Vec(x, 1.25, -0.2); }

        Sample sample() { return new Sample(grip, pos, dir, HEAD); }
    }

    private SimHand main, off;

    @BeforeEach
    void setUp() {
        rec = new FireGestureRecognizer();
        events.clear();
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

    private long count(Type t) { return events.stream().filter(e -> e.type() == t).count(); }

    private List<Type> types() { return events.stream().map(Event::type).toList(); }

    // ------------------------------------------------------------------------------------------------ blast
    @Test
    void punchShootsBlast() {
        main.grip = true;
        move(main, new Vec(0, 0, -4.5), 4);          // 4.5 m/s jab forward
        assertEquals(List.of(Type.BLAST), types());
        assertEquals(Hand.MAIN, events.get(0).hand());
        assertTrue(events.get(0).direction().z() < -0.9);
    }

    @Test
    void punchWithoutGripDoesNothing() {
        move(main, new Vec(0, 0, -4.5), 4);
        assertEquals(List.of(), types());
    }

    @Test
    void oneLongPunchIsOneBlast() {
        main.grip = true;
        move(main, new Vec(0, 0, -5), 8);
        assertEquals(1, count(Type.BLAST));
    }

    @Test
    void alternatingPunchesGiveBarrage() {
        main.grip = off.grip = true;
        for (int i = 0; i < 3; i++) {
            move(main, new Vec(0, 0, -4.5), 3);
            move(main, new Vec(0, 0, 2.25), 6);      // pull back to guard (against the fist direction: no blast)
            idle(1);
            move(off, new Vec(0, 0, -4.5), 3);
            move(off, new Vec(0, 0, 2.25), 6);
            idle(1);
        }
        assertEquals(6, count(Type.BLAST));
        assertEquals(3, events.stream().filter(e -> e.hand() == Hand.OFF).count());
    }

    @Test
    void sidewaysSwipeIsNotAPunch() {
        main.grip = true;
        move(main, new Vec(4.5, 0, 0), 4);           // swiping sideways while the fist points forward
        assertEquals(0, count(Type.BLAST));
    }

    @Test
    void trackingGlitchIsNotAPunch() {
        main.grip = true;
        main.pos = main.pos.add(new Vec(0, 0, -0.5));   // one-tick teleport (10 m/s)
        step();
        idle(3);
        assertEquals(0, count(Type.BLAST));
    }

    // ----------------------------------------------------------------------------------------- flamethrower
    @Test
    void steadyOutstretchedArmStartsFlame_releaseStops() {
        main.grip = true;
        move(main, new Vec(0, 0, -1.5), 4);          // reach out calmly (0.3 m -> hand 0.5 m in front)
        idle(8);
        assertEquals(List.of(Type.FLAME_START), types());
        main.grip = false;
        step();
        assertEquals(List.of(Type.FLAME_START, Type.FLAME_STOP), types());
    }

    @Test
    void handCloseToBodyDoesNotFlame() {
        main.grip = true;
        idle(30);
        assertEquals(List.of(), types());
    }

    @Test
    void pullingArmInStopsFlame() {
        main.grip = true;
        move(main, new Vec(0, 0, -1.5), 4);
        idle(8);
        move(main, new Vec(0, 0, 1.5), 5);
        assertEquals(List.of(Type.FLAME_START, Type.FLAME_STOP), types());
    }

    @Test
    void aimingWhileFlamingKeepsItGoing() {
        main.grip = true;
        move(main, new Vec(0, 0, -1.5), 4);
        idle(8);
        move(main, new Vec(1.0, 0.3, 0), 6);         // sweep the flame sideways
        assertEquals(List.of(Type.FLAME_START), types());
    }

    @Test
    void punchFromOutstretchedArmIsBlastNotFlame() {
        main.grip = true;
        move(main, new Vec(0, 0, -5), 3);
        assertEquals(List.of(Type.BLAST), types());
    }

    // ------------------------------------------------------------------------------------------------- jets
    @Test
    void bothHandsPointingDownStartsJets() {
        main.pos = new Vec(0.3, 1.0, 0);
        off.pos = new Vec(-0.3, 1.0, 0);
        idle(2);
        main.grip = off.grip = true;
        main.dir = off.dir = DOWN;
        idle(6);
        assertEquals(List.of(Type.JETS_START), types());
        main.grip = false;
        step();
        assertEquals(List.of(Type.JETS_START, Type.JETS_STOP), types());
    }

    @Test
    void oneHandDownIsNotJets() {
        main.grip = off.grip = true;
        main.dir = DOWN;
        idle(10);
        assertEquals(0, count(Type.JETS_START));
    }

    @Test
    void jetsSurviveBriefWobble() {
        main.grip = off.grip = true;
        main.dir = off.dir = DOWN;
        idle(6);
        main.dir = new Vec(0, -0.5, -0.86).normalized();   // tilts for 2 ticks
        idle(2);
        main.dir = DOWN;
        idle(5);
        assertEquals(List.of(Type.JETS_START), types());
    }

    @Test
    void noBlastsWhileJetting() {
        main.grip = off.grip = true;
        main.dir = off.dir = DOWN;
        idle(6);
        move(main, new Vec(0, -4.5, 0), 3);              // fast motion along the down-pointing fist
        assertEquals(0, count(Type.BLAST));
    }

    // ------------------------------------------------------------------------------------------------- nova
    @Test
    void slamBothHandsDownIsNova() {
        main.grip = off.grip = true;
        main.pos = new Vec(0.25, 1.6, -0.2);
        off.pos = new Vec(-0.25, 1.6, -0.2);
        idle(3);
        moveBoth(new Vec(0, -3.5, 0), 4);                // 0.7 m slam
        idle(2);
        assertEquals(List.of(Type.NOVA), types());
    }

    @Test
    void oneHandSlamIsNotNova() {
        main.grip = off.grip = true;
        main.pos = new Vec(0.25, 1.6, -0.2);
        idle(3);
        move(main, new Vec(0, -3.5, 0), 4);
        idle(3);
        assertEquals(0, count(Type.NOVA));
    }

    @Test
    void slowLoweringIsNotNova() {
        main.grip = off.grip = true;
        main.pos = new Vec(0.25, 1.6, -0.2);
        off.pos = new Vec(-0.25, 1.6, -0.2);
        idle(3);
        moveBoth(new Vec(0, -1.0, 0), 12);
        idle(3);
        assertEquals(0, count(Type.NOVA));
    }

    @Test
    void novaDoesNotTurnIntoJets() {
        main.grip = off.grip = true;
        main.pos = new Vec(0.25, 1.6, -0.2);
        off.pos = new Vec(-0.25, 1.6, -0.2);
        idle(3);
        main.dir = off.dir = new Vec(0, -0.8, -0.6).normalized();
        moveBoth(new Vec(0, -3.5, 0), 4);
        main.dir = off.dir = DOWN;                       // fists end pointing at the ground
        idle(6);
        assertEquals(List.of(Type.NOVA), types());
    }

    @Test
    void resetStopsRunningMoves() {
        main.grip = true;
        move(main, new Vec(0, 0, -1.5), 4);
        idle(8);
        List<Event> stops = rec.reset();
        assertEquals(List.of(Type.FLAME_STOP), stops.stream().map(Event::type).toList());
    }
}
