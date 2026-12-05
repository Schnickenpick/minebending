package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.minebending.gesture.LightningGestureRecognizer.Event;
import dev.minebending.gesture.LightningGestureRecognizer.Hand;
import dev.minebending.gesture.LightningGestureRecognizer.Sample;
import dev.minebending.gesture.LightningGestureRecognizer.Stage;
import dev.minebending.gesture.LightningGestureRecognizer.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Simulated lightning generation at 20 ticks/s. Player faces -z, head at (0, 1.7, 0). Hands start together in front
 * of the stomach at (±0.05, 1.15, -0.3).
 */
class LightningGestureRecognizerTest {
    private static final double DT = LightningGestureRecognizer.TICK_SECONDS;
    private static final Vec HEAD = new Vec(0, 1.7, 0);
    private static final Vec FWD = new Vec(0, 0, -1);

    private LightningGestureRecognizer rec;
    private final List<Event> events = new ArrayList<>();
    private Vec main, off, mainDir, offDir;
    private boolean mainGrip, offGrip;
    private int t;

    @BeforeEach
    void setUp() {
        rec = new LightningGestureRecognizer();
        events.clear();
        main = new Vec(0.05, 1.15, -0.3);
        off = new Vec(-0.05, 1.15, -0.3);
        mainDir = offDir = FWD;
        mainGrip = offGrip = false;
        idle(3);
    }

    private void step() {
        events.addAll(rec.tick(new Sample(mainGrip, main, mainDir, offGrip, off, offDir, HEAD, FWD)));
        t++;
    }

    private void idle(int n) { for (int i = 0; i < n; i++) step(); }

    private List<Type> types() { return events.stream().map(Event::type).toList(); }

    /** Both hands trace mirrored vertical circles (radius r, period ticks) beside the start point. */
    private void circle(int ticks, double radius, int period) {
        Vec cMain = main.add(new Vec(radius, 0, 0)), cOff = off.add(new Vec(-radius, 0, 0));
        for (int i = 1; i <= ticks; i++) {
            double a = Math.PI + 2 * Math.PI * i / period;      // starts at the hand's current position
            main = cMain.add(new Vec(radius * Math.cos(a), radius * Math.sin(a), 0));
            off = cOff.add(new Vec(-radius * Math.cos(a), radius * Math.sin(a), 0));
            step();
        }
    }

    private void move(boolean mainHand, Vec velocity, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (mainHand) main = main.add(velocity.scale(DT));
            else off = off.add(velocity.scale(DT));
            step();
        }
    }

    private void charge() {
        mainGrip = offGrip = true;
        idle(5);
        circle(40, 0.2, 20);                   // two calm circles: ~1.26 m/s
    }

    // --------------------------------------------------------------------------------------------- full move
    @Test
    void fullSequenceStrikes() {
        charge();
        assertEquals(List.of(Type.GATHER_START, Type.CHARGED), types());
        move(true, new Vec(0.2, 0.6, 1.2), 6);    // pull the main hand back beside the head (z from -0.3 to +0.06)
        assertTrue(types().contains(Type.COCKED), types().toString());
        mainDir = new Vec(0, 0.05, -1).normalized();
        move(true, new Vec(0, 0, -5), 4);           // jab forward
        assertEquals(List.of(Type.GATHER_START, Type.CHARGED, Type.COCKED, Type.STRIKE), types());
        Event strike = events.get(3);
        assertEquals(Hand.MAIN, strike.hand());
        assertTrue(strike.direction().z() < -0.9);
        assertEquals(Stage.IDLE, rec.stage());
    }

    @Test
    void offHandCanStrikeToo() {
        charge();
        move(false, new Vec(-0.2, 0.6, 1.2), 6);
        move(false, new Vec(0, 0, -5), 4);
        assertEquals(Type.STRIKE, events.get(events.size() - 1).type());
        assertEquals(Hand.OFF, events.get(events.size() - 1).hand());
    }

    @Test
    void stormChargesFaster() {
        rec.settings().chargeTicks = 15;
        rec.settings().minTurn = Math.PI;
        mainGrip = offGrip = true;
        idle(5);
        circle(20, 0.2, 20);
        assertEquals(List.of(Type.GATHER_START, Type.CHARGED), types());
    }

    // -------------------------------------------------------------------------------------------- gathering
    @Test
    void needsHandsTogetherToStart() {
        main = new Vec(0.4, 1.15, -0.3);
        off = new Vec(-0.4, 1.15, -0.3);
        mainGrip = offGrip = true;
        idle(10);
        assertEquals(List.of(), types());
    }

    @Test
    void handsTogetherAtHeadHeightDoNotStart() {
        main = new Vec(0.05, 1.65, -0.3);
        off = new Vec(-0.05, 1.65, -0.3);
        idle(2);
        mainGrip = offGrip = true;
        idle(10);
        assertEquals(List.of(), types());
    }

    @Test
    void straightLinesDoNotCharge() {
        mainGrip = offGrip = true;
        idle(5);
        for (int i = 0; i < 4; i++) {        // back and forth sideways: speed fine, but barely any turning
            moveBoth(new Vec(1.0, 0, 0), 10);
            moveBoth(new Vec(-1.0, 0, 0), 10);
        }
        assertTrue(!types().contains(Type.CHARGED), types().toString());
    }

    private void moveBoth(Vec v, int ticks) {
        for (int i = 0; i < ticks; i++) {
            main = main.add(v.scale(DT));
            off = off.add(new Vec(-v.x(), v.y(), v.z()).scale(DT));
            step();
        }
    }

    @Test
    void stoppingMidwayFizzles() {
        mainGrip = offGrip = true;
        idle(5);
        circle(15, 0.2, 20);
        idle(12);
        assertEquals(List.of(Type.GATHER_START, Type.FIZZLE), types());
    }

    @Test
    void jerkyMotionFizzles() {
        mainGrip = offGrip = true;
        idle(5);
        circle(10, 0.2, 20);
        move(true, new Vec(0, 6, 0), 1);
        assertEquals(List.of(Type.GATHER_START, Type.FIZZLE), types());
    }

    @Test
    void releasingGripWhileGatheringFizzles() {
        mainGrip = offGrip = true;
        idle(5);
        circle(10, 0.2, 20);
        offGrip = false;
        step();
        assertEquals(List.of(Type.GATHER_START, Type.FIZZLE), types());
    }

    @Test
    void circlingTooFastIsJerky() {
        mainGrip = offGrip = true;
        idle(5);
        circle(30, 0.3, 8);                       // ~4.7 m/s: frantic waving
        assertTrue(!types().contains(Type.CHARGED));
    }

    // ---------------------------------------------------------------------------------------------- overload
    @Test
    void holdingChargeTooLongOverloads() {
        charge();
        idle(61);
        assertEquals(List.of(Type.GATHER_START, Type.CHARGED, Type.OVERLOAD), types());
    }

    @Test
    void notStrikingAfterPullBackOverloads() {
        charge();
        move(true, new Vec(0.2, 0.6, 1.2), 6);
        idle(31);
        assertEquals(Type.OVERLOAD, events.get(events.size() - 1).type());
    }

    @Test
    void slowPushIsNotAStrike() {
        charge();
        move(true, new Vec(0.2, 0.6, 1.2), 6);
        move(true, new Vec(0, 0, -1.5), 10);      // pushing calmly, not a jab
        assertTrue(!types().contains(Type.STRIKE));
    }

    @Test
    void releasingBothGripsWhenChargedOverloads() {
        charge();
        mainGrip = offGrip = false;
        step();
        assertEquals(Type.OVERLOAD, events.get(events.size() - 1).type());
    }

    @Test
    void progressRisesWhileGathering() {
        mainGrip = offGrip = true;
        idle(5);
        circle(10, 0.2, 20);
        double p = rec.chargeProgress();
        assertTrue(p > 0.1 && p < 1, "progress " + p);
    }
}
