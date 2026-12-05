package dev.minebending.gesture;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Turns per-tick hand samples into bending gestures. Pure logic, no Minecraft classes, fed once per client tick.
 *
 * <p>Gestures (grip must be held, see {@link Sample#gripHeld}):
 * <ul>
 *   <li><b>LIFT</b>: one hand pointing at a bendable block makes a calm upward pull.</li>
 *   <li><b>PILLAR</b>: one hand makes a sharp upward flick.</li>
 *   <li><b>WALL</b>: both grips held, both hands sweep upward together.</li>
 *   <li><b>THROW</b>: a hand holding a block punches, or releases the grip while moving fast.</li>
 *   <li><b>DROP</b>: a hand holding a block releases the grip without moving much.</li>
 * </ul>
 * Upward strokes are classified when they <i>end</i> (hand stops rising), using the stroke's peak speed, so a fast
 * flick is never mistaken for a slow pull halfway through. Detection uses room-space positions (independent of the
 * player walking/jumping); throw directions use world-space positions.
 */
public final class GestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    /** Tunable thresholds (m, m/s). Defaults are first guesses for a standing VR player; tune on real hardware. */
    public static final class Settings {
        /** Upward speed that counts as "rising" (starts a stroke). */
        public double strokeStartSpeed = 0.5;
        /** Upward speed below which a running stroke has ended. */
        public double strokeEndSpeed = 0.25;
        /** Minimum height a stroke must cover to count at all. */
        public double minStrokeHeight = 0.12;
        /** Peak upward speed from which a one-hand stroke is a PILLAR instead of a LIFT. */
        public double pillarPeakSpeed = 2.2;
        /** Minimum peak upward speed of each hand for a WALL. */
        public double wallPeakSpeed = 0.8;
        /** Max ticks between the two hands' stroke ends for a WALL. */
        public int wallMaxTickGap = 6;
        /** Sustained hand speed that throws a held block immediately (punch). */
        public double punchSpeed = 2.5;
        /** Ticks the punch speed must be held (filters tracking glitches). */
        public int punchTicks = 2;
        /** On grip release while holding: faster than this throws, slower drops. */
        public double releaseThrowSpeed = 1.5;
        /** How many ticks back to look for the peak velocity when releasing/punching. */
        public int throwWindowTicks = 6;
    }

    /**
     * One hand's state for one tick, supplied by the game.
     *
     * @param gripHeld         grip button down
     * @param roomPos          hand position in room (play space) coordinates, meters
     * @param worldPos         hand position in world coordinates, meters/blocks
     * @param holdingBlock     this hand currently holds a lifted block
     * @param aimingAtBendable hand points at a block that can be lifted (checked by the game each tick)
     */
    public record Sample(boolean gripHeld, Vec roomPos, Vec worldPos, boolean holdingBlock, boolean aimingAtBendable) {}

    private static final int HISTORY = 20;

    private final Settings settings;
    private final Map<GestureEvent.Hand, HandState> hands = new EnumMap<>(GestureEvent.Hand.class);
    private long tick;

    public GestureRecognizer(Settings settings) {
        this.settings = settings;
        for (GestureEvent.Hand h : GestureEvent.Hand.values()) hands.put(h, new HandState());
    }

    public GestureRecognizer() { this(new Settings()); }

    public Settings settings() { return settings; }

    /** Feed one tick. Returns the gestures recognized this tick (usually none). */
    public List<GestureEvent> tick(Sample main, Sample off) {
        tick++;
        List<GestureEvent> out = new ArrayList<>(2);
        update(GestureEvent.Hand.MAIN, main, off, out);
        update(GestureEvent.Hand.OFF, off, main, out);
        checkWall(out);
        return out;
    }

    /** Forget everything (e.g. when VR is turned off or the player changes dimension). */
    public void reset() {
        for (HandState s : hands.values()) s.clear();
    }

    private void update(GestureEvent.Hand hand, Sample s, Sample other, List<GestureEvent> out) {
        HandState st = hands.get(hand);
        st.push(s);
        boolean pressed = s.gripHeld && !st.prevGrip;
        boolean released = !s.gripHeld && st.prevGrip;
        st.prevGrip = s.gripHeld;

        if (pressed) {
            st.consumed = false;
            st.stroke = null;
            st.aimedAtPress = s.aimingAtBendable;
            st.punchCount = 0;
        }

        // --- holding a block: punch or release --------------------------------------------------------------
        if (st.wasHoldingBlock || s.holdingBlock) {
            if (released && st.wasHoldingBlock) {
                Vec peak = peakWorldVelocity(st);
                boolean fast = peak.length() >= settings.releaseThrowSpeed;
                out.add(new GestureEvent(fast ? GestureEvent.Type.THROW : GestureEvent.Type.DROP, hand, fast ? peak : Vec.ZERO));
                st.consumed = true;
            } else if (s.gripHeld && s.holdingBlock && !st.consumed) {
                double speed = st.worldVelocity(1).length();
                st.punchCount = speed >= settings.punchSpeed ? st.punchCount + 1 : 0;
                if (st.punchCount >= settings.punchTicks) {
                    out.add(new GestureEvent(GestureEvent.Type.THROW, hand, peakWorldVelocity(st)));
                    st.consumed = true;
                }
            }
            st.wasHoldingBlock = s.holdingBlock;
            st.stroke = null;
            return;
        }
        st.wasHoldingBlock = false;

        if (!s.gripHeld || st.consumed) {
            st.stroke = null;
            return;
        }

        // --- upward strokes ---------------------------------------------------------------------------------
        double up = st.roomVelocity(1).y();
        if (st.stroke == null) {
            if (up >= settings.strokeStartSpeed) {
                st.stroke = new Stroke(st.previousRoomPos().y(), tick);
                st.stroke.peak = up;
            }
            return;
        }
        st.stroke.peak = Math.max(st.stroke.peak, up);
        if (up > settings.strokeEndSpeed) return;          // still rising

        // stroke ended
        Stroke stroke = st.stroke;
        st.stroke = null;
        double height = s.roomPos.y() - stroke.startY;
        if (height < settings.minStrokeHeight) return;

        // the other hand is a WALL partner only if it's gripping with nothing in it
        if (other.gripHeld && !other.holdingBlock && !hands.get(hand.other()).consumed) {
            // two-handed: remember it, WALL is decided in checkWall once both strokes are in
            st.finishedStroke = stroke;
            st.finishedStrokeTick = tick;
            return;
        }
        if (stroke.peak >= settings.pillarPeakSpeed) {
            out.add(new GestureEvent(GestureEvent.Type.PILLAR, hand, Vec.ZERO));
            st.consumed = true;
        } else if (st.aimedAtPress || s.aimingAtBendable) {
            out.add(new GestureEvent(GestureEvent.Type.LIFT, hand, Vec.ZERO));
            st.consumed = true;
        }
    }

    private void checkWall(List<GestureEvent> out) {
        HandState a = hands.get(GestureEvent.Hand.MAIN), b = hands.get(GestureEvent.Hand.OFF);
        if (a.finishedStroke != null && b.finishedStroke != null) {
            boolean together = Math.abs(a.finishedStrokeTick - b.finishedStrokeTick) <= settings.wallMaxTickGap;
            boolean strong = a.finishedStroke.peak >= settings.wallPeakSpeed && b.finishedStroke.peak >= settings.wallPeakSpeed;
            if (together && strong) {
                GestureEvent.Hand last = a.finishedStrokeTick >= b.finishedStrokeTick ? GestureEvent.Hand.MAIN : GestureEvent.Hand.OFF;
                out.add(new GestureEvent(GestureEvent.Type.WALL, last, Vec.ZERO));
                a.consumed = b.consumed = true;
            }
            a.finishedStroke = b.finishedStroke = null;
        }
        // a lone two-handed stroke that never got its partner expires
        for (HandState s : hands.values()) {
            if (s.finishedStroke != null && tick - s.finishedStrokeTick > settings.wallMaxTickGap) s.finishedStroke = null;
        }
    }

    private Vec peakWorldVelocity(HandState st) {
        Vec best = Vec.ZERO;
        int n = Math.min(settings.throwWindowTicks, st.samples.size() - 1);
        for (int i = 0; i < n; i++) {
            Vec v = st.worldVelocityAt(i);
            if (v.length() > best.length()) best = v;
        }
        return best;
    }

    private static final class Stroke {
        final double startY;
        final long startTick;
        double peak;

        Stroke(double startY, long startTick) {
            this.startY = startY;
            this.startTick = startTick;
        }
    }

    private static final class HandState {
        /** newest first */
        final ArrayDeque<Sample> samples = new ArrayDeque<>(HISTORY + 1);
        boolean prevGrip, consumed, aimedAtPress, wasHoldingBlock;
        int punchCount;
        Stroke stroke, finishedStroke;
        long finishedStrokeTick;

        void push(Sample s) {
            samples.addFirst(s);
            if (samples.size() > HISTORY) samples.removeLast();
        }

        void clear() {
            samples.clear();
            prevGrip = consumed = aimedAtPress = wasHoldingBlock = false;
            punchCount = 0;
            stroke = finishedStroke = null;
        }

        Vec previousRoomPos() {
            Iterator<Sample> it = samples.iterator();
            Sample newest = it.next();
            return it.hasNext() ? it.next().roomPos : newest.roomPos;
        }

        /** room-space velocity over the last {@code n} ticks, m/s */
        Vec roomVelocity(int n) {
            Sample[] arr = samples.toArray(new Sample[0]);
            int k = Math.min(n, arr.length - 1);
            if (k <= 0) return Vec.ZERO;
            return arr[0].roomPos.sub(arr[k].roomPos).scale(1.0 / (k * TICK_SECONDS));
        }

        Vec worldVelocity(int n) { return worldVelocityAt(0, n); }

        /** world-space velocity of the one-tick step ending {@code age} ticks ago */
        Vec worldVelocityAt(int age) { return worldVelocityAt(age, 1); }

        private Vec worldVelocityAt(int age, int n) {
            Sample[] arr = samples.toArray(new Sample[0]);
            if (age + n >= arr.length) return Vec.ZERO;
            return arr[age].worldPos.sub(arr[age + n].worldPos).scale(1.0 / (n * TICK_SECONDS));
        }
    }
}
