package dev.minebending.gesture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.minebending.gesture.SwirlTracker.Result;
import org.junit.jupiter.api.Test;

class SwirlTrackerTest {
    /** Mouse moving in a circle: 'period' ticks per circle, 'speed' degrees per tick. */
    private static Result swirl(SwirlTracker s, int ticks, int period, double speed) {
        Result r = Result.GATHERING;
        for (int i = 0; i < ticks; i++) {
            double a = 2 * Math.PI * i / period;
            r = s.tick(-Math.sin(a) * speed, Math.cos(a) * speed);
        }
        return r;
    }

    @Test
    void steadyCirclesCharge() {
        SwirlTracker s = new SwirlTracker();
        assertEquals(Result.GATHERING, swirl(s, 20, 15, 10));
        assertEquals(Result.CHARGED, swirl(s, 20, 15, 10));
    }

    @Test
    void shakingLeftRightDoesNotCharge() {
        SwirlTracker s = new SwirlTracker();
        Result r = Result.GATHERING;
        for (int i = 0; i < 80; i++) r = s.tick((i / 5) % 2 == 0 ? 10 : -10, 0);
        assertEquals(Result.GATHERING, r);
    }

    @Test
    void stoppingBreaks() {
        SwirlTracker s = new SwirlTracker();
        swirl(s, 15, 15, 10);
        Result r = Result.GATHERING;
        for (int i = 0; i < 13; i++) r = s.tick(0, 0);
        assertEquals(Result.BROKEN, r);
    }

    @Test
    void flickBreaks() {
        SwirlTracker s = new SwirlTracker();
        swirl(s, 10, 15, 10);
        assertEquals(Result.BROKEN, s.tick(80, 0));
    }
}
