package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minebending.gesture.GliderGestureRecognizer.Event;
import dev.minebending.gesture.GliderGestureRecognizer.Sample;
import dev.minebending.gesture.GliderGestureRecognizer.Type;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Simulated VR motion at 20 ticks/s, room space in meters. The player faces -z, head at 1.7 m. */
class GliderGestureRecognizerTest {
    private static final double DT = GliderGestureRecognizer.TICK_SECONDS;
    private static final Vec HEAD = new Vec(0, 1.7, 0);
    private static final Vec FORWARD = new Vec(0, 0, -1);

    private GliderGestureRecognizer rec;
    private final List<Event> events = new ArrayList<>();
    private Vec main, off;
    private boolean holding = true, airborne, gliding;

    @BeforeEach
    void setUp() {
        rec = new GliderGestureRecognizer();
        events.clear();
        relaxed();
        idle(3);
    }

    private void relaxed() {          // arms hanging at the sides
        main = new Vec(0.25, 1.0, -0.05);
        off = new Vec(-0.25, 1.0, -0.05);
    }

    private void spread() {           // arms out wide like wings
        main = new Vec(0.75, 1.45, -0.1);
        off = new Vec(-0.75, 1.45, -0.1);
    }

    private void step() {
        List<Event> out = rec.tick(new Sample(holding, airborne, gliding, main, off, HEAD, FORWARD));
        events.addAll(out);
        for (Event e : out) {          // the game reacts like the client would
            if (e.type() == Type.OPEN) gliding = true;
            if (e.type() == Type.CLOSE) gliding = false;
        }
    }

    private void idle(int ticks) { for (int i = 0; i < ticks; i++) step(); }

    private void moveBoth(Vec velocity, int ticks) {
        for (int i = 0; i < ticks; i++) {
            main = main.add(velocity.scale(DT));
            off = off.add(velocity.scale(DT));
            step();
        }
    }

    private List<Type> types() { return events.stream().map(Event::type).toList(); }

    @Test
    void spreadingArmsInTheAirOpensGlider() {
        airborne = true;
        idle(3);
        spread();
        idle(4);
        assertEquals(List.of(Type.OPEN), types());
    }

    @Test
    void spreadingArmsOnTheGroundDoesNothing() {
        spread();
        idle(20);
        assertEquals(List.of(), types());
    }

    @Test
    void withoutGliderNothingHappens() {
        holding = false;
        airborne = true;
        idle(3);
        spread();
        idle(10);
        assertEquals(List.of(), types());
    }

    @Test
    void spreadWhileJumpingOpensOnlyAfterAMoment() {
        spread();
        idle(3);
        airborne = true;               // jumped with arms already out
        idle(2);
        assertEquals(List.of(), types());
        idle(4);
        assertEquals(List.of(Type.OPEN), types());
    }

    @Test
    void bringingArmsInClosesGlider() {
        airborne = true;
        idle(3);
        spread();
        idle(4);
        relaxed();
        idle(5);
        assertEquals(List.of(Type.OPEN, Type.CLOSE), types());
    }

    @Test
    void glideStartedWithJumpKeyIsNotClosedByRelaxedArms() {
        airborne = true;
        gliding = true;                // opened with the jump button, arms hanging
        idle(30);
        assertEquals(List.of(), types());
    }

    @Test
    void pushingBothHandsBackBoosts() {
        airborne = true;
        idle(3);
        spread();
        idle(4);
        moveBoth(new Vec(0, 0, 3), 4);           // stroke backwards (+z)
        assertEquals(List.of(Type.OPEN, Type.BOOST), types());
    }

    @Test
    void oneLongStrokeIsOneBoost_twoStrokesTwo() {
        airborne = true;
        idle(3);
        spread();
        idle(4);
        moveBoth(new Vec(0, 0, 3), 8);
        moveBoth(new Vec(0, 0, -1.5), 8);        // bring the hands forward calmly
        idle(2);
        moveBoth(new Vec(0, 0, 3), 4);
        assertEquals(List.of(Type.OPEN, Type.BOOST, Type.BOOST), types());
    }

    @Test
    void oneHandBackIsNoBoost() {
        airborne = true;
        idle(3);
        spread();
        idle(4);
        for (int i = 0; i < 6; i++) {
            main = main.add(new Vec(0, 0, 3).scale(DT));
            step();
        }
        assertEquals(List.of(Type.OPEN), types());
    }

    @Test
    void noBoostBeforeGliding() {
        airborne = true;
        moveBoth(new Vec(0, 0, 3), 6);
        assertEquals(List.of(), types());
    }
}
