package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
 * The extra ways to spend a full lightning charge: call down (storm only) and burst. Same simulated setup as
 * {@link LightningGestureRecognizerTest}: player faces -z, head at (0, 1.7, 0), hands start together in front of the
 * stomach.
 */
class LightningAbilitiesGestureTest {
    private static final double DT = LightningGestureRecognizer.TICK_SECONDS;
    private static final Vec HEAD = new Vec(0, 1.7, 0);
    private static final Vec FWD = new Vec(0, 0, -1);

    private LightningGestureRecognizer rec;
    private final List<Event> events = new ArrayList<>();
    private Vec main, off, mainDir, offDir;
    private boolean mainGrip, offGrip;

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

    private void step() { events.addAll(rec.tick(new Sample(mainGrip, main, mainDir, offGrip, off, offDir, HEAD, FWD))); }

    private void idle(int n) { for (int i = 0; i < n; i++) step(); }

    private List<Type> types() { return events.stream().map(Event::type).toList(); }

    private Event last() { return events.get(events.size() - 1); }

    private void circle(int ticks, double radius, int period) {
        Vec cMain = main.add(new Vec(radius, 0, 0)), cOff = off.add(new Vec(-radius, 0, 0));
        for (int i = 1; i <= ticks; i++) {
            double a = Math.PI + 2 * Math.PI * i / period;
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

    private void moveBoth(Vec velocity, int ticks) {
        for (int i = 0; i < ticks; i++) {
            main = main.add(velocity.scale(DT));
            off = off.add(velocity.scale(DT));
            step();
        }
    }

    private void charge() {
        mainGrip = offGrip = true;
        idle(5);
        circle(40, 0.2, 20);
        assertEquals(List.of(Type.GATHER_START, Type.CHARGED), types());
    }

    /** Main hand up beside/over the head: y 1.15 -> 2.05, ending just in front of the head. */
    private void raiseMain() {
        move(true, new Vec(-0.5, 3.0, 0.9), 6);
    }

    // -------------------------------------------------------------------------------------------- burst
    @Test
    void slammingBothHandsDownWhenChargedBursts() {
        charge();
        moveBoth(new Vec(0, -4, 0), 3);            // 0.6 m down, fast
        idle(1);
        assertEquals(List.of(Type.GATHER_START, Type.CHARGED, Type.BURST), types());
        assertEquals(Stage.IDLE, rec.stage());
    }

    @Test
    void burstWorksAfterPullingBackToo() {
        charge();
        move(true, new Vec(0.2, 0.6, 1.2), 6);     // pulled back: COCKED
        assertTrue(types().contains(Type.COCKED));
        moveBoth(new Vec(0, -4, 0), 3);
        idle(1);
        assertEquals(Type.BURST, last().type());
        assertFalse(types().contains(Type.STRIKE));
    }

    @Test
    void oneHandSlamIsNotABurst() {
        charge();
        move(true, new Vec(0, -4, 0), 3);
        idle(2);
        assertFalse(types().contains(Type.BURST), types().toString());
        assertFalse(types().contains(Type.STRIKE), types().toString());
    }

    @Test
    void shortTwitchIsNotABurst() {
        charge();
        moveBoth(new Vec(0, -4, 0), 1);            // 0.2 m: too short
        idle(2);
        assertFalse(types().contains(Type.BURST), types().toString());
    }

    @Test
    void keepCirclingAfterChargeIsNotABurst() {
        charge();
        circle(24, 0.25, 12);                       // fast clean circles (~2.6 m/s), both hands dip together
        assertFalse(types().contains(Type.BURST), types().toString());
    }

    @Test
    void slamBeforeChargingDoesNothing() {
        mainGrip = offGrip = true;
        main = new Vec(0.3, 1.5, -0.3);
        off = new Vec(-0.3, 1.5, -0.3);
        idle(3);
        moveBoth(new Vec(0, -4, 0), 3);             // that's the fire nova, not lightning
        idle(2);
        assertEquals(List.of(), types());
    }

    // ---------------------------------------------------------------------------------------- call down
    @Test
    void raiseAndSlamCallsDownInAStorm() {
        rec.settings().storm = true;
        charge();
        raiseMain();
        idle(3);
        assertTrue(types().contains(Type.RAISED), types().toString());
        assertEquals(Stage.RAISED, rec.stage());
        mainDir = new Vec(0, -0.6, -0.8);
        move(true, new Vec(0, -4, -1.5), 4);
        Event call = last();
        assertEquals(Type.CALL_DOWN, call.type());
        assertEquals(Hand.MAIN, call.hand());
        assertTrue(call.direction().y() < -0.5 && call.direction().z() < -0.7, call.direction().toString());
        assertFalse(types().contains(Type.STRIKE));
        assertFalse(types().contains(Type.BURST));
        assertEquals(Stage.IDLE, rec.stage());
    }

    @Test
    void offHandCanCallDown() {
        rec.settings().storm = true;
        charge();
        move(false, new Vec(0.5, 3.0, 0.9), 6);
        idle(3);
        assertEquals(Hand.OFF, events.get(events.size() - 1).hand());
        move(false, new Vec(0, -4, -1.5), 4);
        assertEquals(Type.CALL_DOWN, last().type());
        assertEquals(Hand.OFF, last().hand());
    }

    @Test
    void noCallDownWithoutAStorm() {
        charge();
        raiseMain();
        idle(3);
        move(true, new Vec(0, -4, -1.5), 4);
        assertFalse(types().contains(Type.RAISED), types().toString());
        assertFalse(types().contains(Type.CALL_DOWN), types().toString());
    }

    @Test
    void raisedHandLoweredSlowlyOverloads() {
        rec.settings().storm = true;
        charge();
        raiseMain();
        idle(3);
        move(true, new Vec(0, -0.5, 0), 20);       // drifting down, no slam
        idle(25);
        assertEquals(Type.OVERLOAD, last().type());
        assertFalse(types().contains(Type.CALL_DOWN));
    }

    @Test
    void lettingGoWhileRaisedOverloads() {
        rec.settings().storm = true;
        charge();
        raiseMain();
        idle(3);
        mainGrip = false;
        step();
        assertEquals(Type.OVERLOAD, last().type());
    }

    @Test
    void normalStrikeStillWorksInAStorm() {
        rec.settings().storm = true;
        charge();
        move(true, new Vec(0.2, 0.6, 1.2), 6);
        move(true, new Vec(0, 0, -5), 4);
        assertEquals(List.of(Type.GATHER_START, Type.CHARGED, Type.COCKED, Type.STRIKE), types());
    }

    @Test
    void slammingBothHandsInAStormIsStillABurst() {
        rec.settings().storm = true;
        charge();
        moveBoth(new Vec(0, -4, 0), 3);
        idle(1);
        assertEquals(Type.BURST, last().type());
        assertFalse(types().contains(Type.RAISED));
    }
}
