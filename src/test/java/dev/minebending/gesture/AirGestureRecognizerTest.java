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
    /** Circle phase of each hand (radians), advanced by {@link #circle}. */
    private double phaseMain, phaseOff;

    /**
     * Both hands stir horizontal circles around their own centers in front of the body.
     *
     * @param revsPerSecond turning speed; negative = the other way round
     * @param mirrored      the off hand turns the opposite way (like stirring with both hands outward)
     */
    private void circle(int ticks, double radius, double revsPerSecond, boolean mirrored, boolean vertical) {
        Vec cMain = main.pos.sub(offset(phaseMain, radius, vertical));
        Vec cOff = off.pos.sub(offset(phaseOff, radius, vertical));
        double step = 2 * Math.PI * revsPerSecond * DT;
        for (int i = 0; i < ticks; i++) {
            phaseMain += step;
            phaseOff += mirrored ? -step : step;
            main.pos = cMain.add(offset(phaseMain, radius, vertical));
            off.pos = cOff.add(offset(phaseOff, radius, vertical));
            step();
        }
    }

    private static Vec offset(double phase, double radius, boolean vertical) {
        return vertical ? new Vec(Math.cos(phase) * radius, Math.sin(phase) * radius, 0)
                : new Vec(Math.cos(phase) * radius, 0, Math.sin(phase) * radius);
    }

    private void handsInFront() {
        main.pos = new Vec(0.25, 1.3, -0.4);
        off.pos = new Vec(-0.25, 1.3, -0.4);
        idle(2);
    }

    @Test
    void circlingBothHandsSpawnsTornado_stoppingEndsIt() {
        handsInFront();
        main.grip = off.grip = true;
        circle(25, 0.3, 1.0, false, false);
        assertEquals(List.of(Type.TORNADO), types());
        assertTrue(events.get(0).direction().z() < -0.9, "tornado goes where you look");
        assertTrue(rec.tornadoActive());
        circle(60, 0.3, 1.0, false, false);           // keep stirring: channel goes on
        assertEquals(List.of(Type.TORNADO), types());
        idle(12);                                      // stop
        assertEquals(List.of(Type.TORNADO, Type.TORNADO_STOP), types());
        assertTrue(!rec.tornadoActive());
    }

    @Test
    void tornadoNeedsAboutASecondOfCircling() {
        handsInFront();
        main.grip = off.grip = true;
        circle(12, 0.3, 1.0, false, false);
        assertEquals(List.of(), types());
        assertTrue(rec.tornadoProgress() > 0.4 && rec.tornadoProgress() < 1);
        circle(8, 0.3, 1.0, false, false);
        assertEquals(List.of(Type.TORNADO), types());
    }

    @Test
    void mirroredAndReversedCirclesWorkToo() {
        handsInFront();
        main.grip = off.grip = true;
        circle(25, 0.25, -0.8, true, false);
        assertEquals(List.of(Type.TORNADO), types());
    }

    @Test
    void releasingAGripEndsTornado() {
        handsInFront();
        main.grip = off.grip = true;
        circle(25, 0.3, 1.0, false, false);
        off.grip = false;
        step();
        assertEquals(List.of(Type.TORNADO, Type.TORNADO_STOP), types());
    }

    @Test
    void shortPauseKeepsTornado() {
        handsInFront();
        main.grip = off.grip = true;
        circle(25, 0.3, 1.0, false, false);
        idle(5);                                       // a hiccup
        circle(20, 0.3, 1.0, false, false);
        assertEquals(List.of(Type.TORNADO), types());
    }

    @Test
    void oneHandCirclingIsNotTornado() {
        handsInFront();
        main.grip = off.grip = true;
        Vec c = main.pos.sub(new Vec(0.3, 0, 0));
        for (int i = 1; i <= 40; i++) {
            double a = 2 * Math.PI * i * DT;
            main.pos = c.add(new Vec(Math.cos(a) * 0.3, 0, Math.sin(a) * 0.3));
            step();
        }
        assertEquals(0, count(Type.TORNADO));
    }

    @Test
    void circlingWithoutGripsDoesNothing() {
        handsInFront();
        circle(40, 0.3, 1.0, false, false);
        assertEquals(List.of(), types());
    }

    @Test
    void verticalCirclesAreNotTornado() {
        handsInFront();
        main.grip = off.grip = true;
        circle(40, 0.3, 1.0, false, true);
        assertEquals(0, count(Type.TORNADO));
    }

    @Test
    void sideToSideSweepsAreNotTornado() {
        handsInFront();
        main.grip = off.grip = true;
        for (int i = 0; i < 4; i++) {
            moveBoth(new Vec(-2.5, 0, 0), 6);         // straight sweeps with sharp reversals: no smooth turning
            moveBoth(new Vec(2.5, 0, 0), 6);
        }
        assertEquals(0, count(Type.TORNADO));
    }

    @Test
    void bigFastCirclesDontShootBlasts() {
        handsInFront();
        main.grip = off.grip = true;
        phaseMain = phaseOff = Math.PI;               // start moving forward (-z), the worst case for a blast
        circle(40, 0.4, 1.2, false, false);           // ~3 m/s hand speed
        assertEquals(0, count(Type.BLAST));
        assertEquals(1, count(Type.TORNADO));
    }

    @Test
    void noShieldOrBlastWhileChannellingTornado() {
        handsInFront();
        main.grip = off.grip = true;
        circle(25, 0.3, 1.0, false, false);
        main.pos = new Vec(0.65, 1.4, -0.15);
        off.pos = new Vec(-0.65, 1.4, -0.15);
        step();
        for (int i = 0; i < 4; i++) step();            // arms spread and still: would be a shield, but tornado ends first
        assertTrue(count(Type.SHIELD_START) == 0);
        assertEquals(0, count(Type.BLAST));
    }

    @Test
    void twoHandShoveForwardIsTwoBlastsNotTornado() {
        main.grip = off.grip = true;
        moveBoth(new Vec(0, 0, -4), 3);
        assertEquals(List.of(Type.BLAST, Type.BLAST), types());
    }

    @Test
    void circlingWhileShieldingStopsShieldAndCastsTornado() {
        spreadArms();
        main.grip = off.grip = true;
        idle(7);
        circle(25, 0.3, 1.0, false, false);
        assertEquals(List.of(Type.SHIELD_START, Type.SHIELD_STOP, Type.TORNADO), types());
    }

    @Test
    void resetStopsTornado() {
        handsInFront();
        main.grip = off.grip = true;
        circle(25, 0.3, 1.0, false, false);
        List<Event> stops = rec.reset();
        assertEquals(List.of(Type.TORNADO_STOP), stops.stream().map(Event::type).toList());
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
