package dev.minebending.gesture;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Turns VR hand motion into waterbending moves. Pure logic (no Minecraft classes) so it is unit-tested with simulated
 * motion. Feed it one {@link Sample} per hand every client tick (20/s). Detection uses room-space positions (walking,
 * flying or snap-turning never looks like a gesture); throw and wave directions use world-space motion.
 *
 * <ul>
 *   <li><b>Draw</b>: grip one empty hand (the other hand not gripping, or holding an orb), point at water/ice/snow and
 *       pull up calmly. A water orb flies to that hand.</li>
 *   <li><b>Throw / drop</b>: a hand holding an orb punches, or releases grip while swinging (throw); releasing
 *       without moving drops it.</li>
 *   <li><b>Wave</b>: both grips, push both hands forward together.</li>
 *   <li><b>Freeze</b>: both grips, slam both hands down together.</li>
 *   <li><b>Shield</b>: both grips, hold the hands together steady (e.g. in front of the chest) -> starts; ends when the
 *       hands move apart or a grip is released.</li>
 * </ul>
 * One empty gripping hand = one-hand moves (draw); two empty gripping hands = two-hand moves (wave, freeze, shield),
 * so the two groups can't cross-trigger.
 */
public final class WaterGestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    public enum Type { DRAW, THROW, DROP, WAVE, FREEZE, SHIELD_START, SHIELD_STOP }

    public enum Hand { MAIN, OFF }

    /**
     * @param vector THROW: world hand velocity in m/s; WAVE: world-space horizontal push direction (unit); else ZERO
     */
    public record Event(Type type, Hand hand, Vec vector) {}

    /**
     * @param gripHeld       grip pressed (and the hand is free for bending)
     * @param pos            hand position, room space (m)
     * @param worldPos       hand position, world space (blocks)
     * @param holdingOrb     this hand currently holds a water orb
     * @param aimingAtWater  the hand points at something water can be drawn from (checked by the game each tick)
     */
    public record Sample(boolean gripHeld, Vec pos, Vec worldPos, boolean holdingOrb, boolean aimingAtWater) {}

    /** Thresholds (m, m/s, ticks). First guesses for a standing VR player; tune on real hardware. */
    public static final class Settings {
        public double drawStartSpeed = 0.5;        // upward speed that starts a pull
        public double drawEndSpeed = 0.25;         // pull has ended below this
        public double drawMinHeight = 0.12;        // pull must cover at least this
        public double drawMaxPeak = 4.0;           // faster than this is a glitch/flick, not a calm pull

        public double punchSpeed = 2.5;            // holding an orb: sustained speed that throws it
        public int punchTicks = 2;
        public double releaseThrowSpeed = 1.5;     // grip released faster than this throws, slower drops
        public int throwWindowTicks = 6;

        public double waveSpeed = 1.6;             // horizontal speed of each hand
        public int waveTicks = 2;                  // consecutive ticks
        public double waveMaxRise = 0.8;           // |vertical| <= horizontal * this (forward, maybe slightly up)
        public double waveSameDirection = 0.6;     // cos between the two hands' directions
        public double waveRearmSpeed = 1.0;        // both hands must slow below this before the next wave

        public double freezeSpeed = 2.0;           // downward m/s
        public double freezeDistance = 0.25;       // each hand travels at least this far down
        public int freezeMaxTickGap = 4;           // both hands within this many ticks
        public int freezeMinTicks = 2;             // a one-tick jump (tracking glitch, recenter) is not a slam

        public double shieldTogether = 0.25;       // hands closer than this
        public double shieldApart = 0.45;          // hands further apart than this -> stop
        public double shieldStillSpeed = 0.8;
        public int shieldHoldTicks = 6;
        public int shieldGraceTicks = 3;
    }

    private static final int HISTORY = 8;

    private static final class HandState {
        Vec prevPos, prevWorld;
        boolean prevGrip, consumed, aimedAtPress, wasHolding;
        int punchCount;
        /** newest first: room and world velocity per tick */
        final ArrayDeque<Vec> roomVel = new ArrayDeque<>(HISTORY + 1);
        final ArrayDeque<Vec> worldVel = new ArrayDeque<>(HISTORY + 1);
        // upward pull (draw)
        double pullStartY = Double.NaN;
        double pullPeak;
        // downward slam (freeze)
        double slamStartY = Double.NaN;
        int slamDoneTick = Integer.MIN_VALUE / 2;
        int slamTicks;
        double slamDrop;
        // forward push (wave)
        int pushTicks;
    }

    private final Settings settings;
    private final HandState[] hands = {new HandState(), new HandState()};
    private int tick;
    private boolean shield;
    private int shieldHold, shieldLost;
    private boolean waveArmed = true;
    private int lastFreezeTick = Integer.MIN_VALUE / 2;

    public WaterGestureRecognizer() { this(new Settings()); }

    public WaterGestureRecognizer(Settings settings) { this.settings = settings; }

    public boolean shieldActive() { return shield; }

    public List<Event> tick(Sample main, Sample off) {
        tick++;
        List<Event> out = new ArrayList<>(2);
        Sample[] s = {main, off};
        Vec[] vel = new Vec[2];
        for (int i = 0; i < 2; i++) {
            HandState h = hands[i];
            vel[i] = h.prevPos == null ? Vec.ZERO : s[i].pos().sub(h.prevPos).scale(1.0 / TICK_SECONDS);
            Vec wv = h.prevWorld == null ? Vec.ZERO : s[i].worldPos().sub(h.prevWorld).scale(1.0 / TICK_SECONDS);
            push(h.roomVel, vel[i]);
            push(h.worldVel, wv);
            trackSlam(h, s[i], vel[i]);
        }
        boolean twoHand = main.gripHeld() && off.gripHeld() && !main.holdingOrb() && !off.holdingOrb();

        boolean[] busy = new boolean[2];
        for (int i = 0; i < 2; i++) busy[i] = tickHolding(hand(i), hands[i], s[i], out);
        tickShield(s, vel, twoHand, out);
        tickFreeze(twoHand, out);
        tickWave(s, vel, twoHand, out);
        for (int i = 0; i < 2; i++) tickDraw(hand(i), hands[i], s[i], s[1 - i], vel[i], busy[i], out);

        for (int i = 0; i < 2; i++) {
            hands[i].prevPos = s[i].pos();
            hands[i].prevWorld = s[i].worldPos();
            hands[i].prevGrip = s[i].gripHeld();
        }
        return out;
    }

    /** Throw/drop for a hand that holds (or just held) an orb. Returns true if the hand is busy with an orb. */
    private boolean tickHolding(Hand hand, HandState h, Sample s, List<Event> out) {
        boolean pressed = s.gripHeld() && !h.prevGrip;
        boolean released = !s.gripHeld() && h.prevGrip;
        if (pressed) {
            h.consumed = false;
            h.pullStartY = Double.NaN;
            h.aimedAtPress = s.aimingAtWater();
            h.punchCount = 0;
        }
        if (!h.wasHolding && !s.holdingOrb()) return false;
        if (s.holdingOrb() && !h.wasHolding) {          // the orb just arrived (e.g. right after a draw): ready to throw
            h.consumed = false;
            h.punchCount = 0;
        }
        if (released && h.wasHolding && !h.consumed) {      // (consumed: already thrown by a punch)
            Vec peak = peakThrowVelocity(h);
            boolean fast = peakRoomSpeed(h) >= settings.releaseThrowSpeed;
            out.add(new Event(fast ? Type.THROW : Type.DROP, hand, fast ? peak : Vec.ZERO));
            h.consumed = true;
        } else if (s.gripHeld() && s.holdingOrb() && !h.consumed) {
            double speed = h.roomVel.peekFirst().length();
            h.punchCount = speed >= settings.punchSpeed ? h.punchCount + 1 : 0;
            if (h.punchCount >= settings.punchTicks) {
                out.add(new Event(Type.THROW, hand, peakThrowVelocity(h)));
                h.consumed = true;
            }
        }
        h.wasHolding = s.holdingOrb();
        h.pullStartY = Double.NaN;
        return true;
    }

    private void tickShield(Sample[] s, Vec[] v, boolean twoHand, List<Event> out) {
        double dist = s[0].pos().sub(s[1].pos()).length();
        if (shield) {
            boolean released = !s[0].gripHeld() || !s[1].gripHeld() || s[0].holdingOrb() || s[1].holdingOrb();
            shieldLost = dist > settings.shieldApart ? shieldLost + 1 : 0;
            if (released || shieldLost > settings.shieldGraceTicks) stopShield(out);
            return;
        }
        boolean pose = twoHand && dist <= settings.shieldTogether
                && v[0].length() < settings.shieldStillSpeed && v[1].length() < settings.shieldStillSpeed;
        shieldHold = pose ? shieldHold + 1 : 0;
        if (shieldHold >= settings.shieldHoldTicks) {
            shield = true;
            shieldLost = 0;
            out.add(new Event(Type.SHIELD_START, Hand.MAIN, Vec.ZERO));
        }
    }

    private void stopShield(List<Event> out) {
        shield = false;
        shieldHold = 0;
        shieldLost = 0;
        out.add(new Event(Type.SHIELD_STOP, Hand.MAIN, Vec.ZERO));
    }

    /** Track fast downward strokes per hand; a finished stroke is remembered for the freeze check. */
    private void trackSlam(HandState h, Sample s, Vec v) {
        boolean down = s.gripHeld() && !s.holdingOrb() && -v.y() >= settings.freezeSpeed;
        if (down) {
            if (Double.isNaN(h.slamStartY)) {
                h.slamStartY = h.prevPos != null ? h.prevPos.y() : s.pos().y();
                h.slamTicks = 0;
            }
            h.slamTicks++;
        } else if (!Double.isNaN(h.slamStartY)) {
            h.slamDrop = h.slamTicks >= settings.freezeMinTicks ? h.slamStartY - s.pos().y() : 0;
            h.slamDoneTick = tick;
            h.slamStartY = Double.NaN;
        }
    }

    private void tickFreeze(boolean twoHand, List<Event> out) {
        HandState a = hands[0], b = hands[1];
        boolean bothDone = a.slamDoneTick > lastFreezeTick && b.slamDoneTick > lastFreezeTick
                && Math.max(a.slamDoneTick, b.slamDoneTick) == tick
                && Math.abs(a.slamDoneTick - b.slamDoneTick) <= settings.freezeMaxTickGap
                && a.slamDrop >= settings.freezeDistance && b.slamDrop >= settings.freezeDistance;
        if (bothDone && twoHand) {
            lastFreezeTick = tick;
            if (shield) stopShield(out);
            out.add(new Event(Type.FREEZE, Hand.MAIN, Vec.ZERO));
        }
    }

    private void tickWave(Sample[] s, Vec[] v, boolean twoHand, List<Event> out) {
        if (v[0].length() < settings.waveRearmSpeed && v[1].length() < settings.waveRearmSpeed) waveArmed = true;
        for (int i = 0; i < 2; i++) {
            double hs = horizontal(v[i]).length();
            boolean pushing = s[i].gripHeld() && !s[i].holdingOrb() && hs >= settings.waveSpeed && Math.abs(v[i].y()) <= hs * settings.waveMaxRise;
            hands[i].pushTicks = pushing ? hands[i].pushTicks + 1 : 0;
        }
        if (!twoHand || !waveArmed) return;
        if (hands[0].pushTicks < settings.waveTicks || hands[1].pushTicks < settings.waveTicks) return;
        Vec d0 = horizontal(v[0]).normalized(), d1 = horizontal(v[1]).normalized();
        if (dot(d0, d1) < settings.waveSameDirection) return;          // hands moving apart/together, not pushing

        Vec world = horizontal(hands[0].worldVel.peekFirst().add(hands[1].worldVel.peekFirst())).normalized();
        if (world.length() < 0.5) world = d0.add(d1).normalized();
        waveArmed = false;
        hands[0].pushTicks = hands[1].pushTicks = 0;
        if (shield) stopShield(out);
        out.add(new Event(Type.WAVE, Hand.MAIN, world));
    }

    private void tickDraw(Hand hand, HandState h, Sample s, Sample other, Vec v, boolean busy, List<Event> out) {
        if (busy || !s.gripHeld() || h.consumed || shield) {
            h.pullStartY = Double.NaN;
            return;
        }
        double up = v.y();
        if (Double.isNaN(h.pullStartY)) {
            if (up >= settings.drawStartSpeed) {
                h.pullStartY = h.prevPos != null ? h.prevPos.y() : s.pos().y();
                h.pullPeak = up;
            }
            return;
        }
        h.pullPeak = Math.max(h.pullPeak, up);
        if (up > settings.drawEndSpeed) return;                         // still rising

        double height = s.pos().y() - h.pullStartY;
        h.pullStartY = Double.NaN;
        boolean partner = other.gripHeld() && !other.holdingOrb();      // two empty grips = two-hand moves only
        if (height < settings.drawMinHeight || partner || h.pullPeak > settings.drawMaxPeak) return;
        if (h.aimedAtPress || s.aimingAtWater()) {
            out.add(new Event(Type.DRAW, hand, Vec.ZERO));
            h.consumed = true;
        }
    }

    /** Forget everything (VR off, element changed). Returns stop events for anything that was running. */
    public List<Event> reset() {
        List<Event> out = new ArrayList<>(1);
        if (shield) out.add(new Event(Type.SHIELD_STOP, Hand.MAIN, Vec.ZERO));
        hands[0] = new HandState();
        hands[1] = new HandState();
        shield = false;
        shieldHold = shieldLost = 0;
        waveArmed = true;
        return out;
    }

    // ---------------------------------------------------------------------------------------------- helpers
    private static Hand hand(int i) { return i == 0 ? Hand.MAIN : Hand.OFF; }

    private static void push(ArrayDeque<Vec> q, Vec v) {
        q.addFirst(v);
        if (q.size() > HISTORY) q.removeLast();
    }

    private double peakRoomSpeed(HandState h) {
        double best = 0;
        int n = 0;
        for (Vec v : h.roomVel) {
            if (n++ >= settings.throwWindowTicks) break;
            best = Math.max(best, v.length());
        }
        return best;
    }

    /** World velocity of the tick (within the throw window) where the hand moved fastest in room space. */
    private Vec peakThrowVelocity(HandState h) {
        Vec best = Vec.ZERO;
        double bestSpeed = -1;
        Iterator<Vec> room = h.roomVel.iterator(), world = h.worldVel.iterator();
        for (int n = 0; n < settings.throwWindowTicks && room.hasNext() && world.hasNext(); n++) {
            Vec r = room.next(), w = world.next();
            if (r.length() > bestSpeed) {
                bestSpeed = r.length();
                best = w;
            }
        }
        return best;
    }

    private static double dot(Vec a, Vec b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }

    private static Vec horizontal(Vec v) { return new Vec(v.x(), 0, v.z()); }
}
