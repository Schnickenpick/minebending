package dev.minebending.gesture;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns VR hand motion into airbending moves. Pure logic (no Minecraft classes) so it is unit-tested with simulated
 * motion. Feed it one {@link Sample} per hand every client tick (20/s); positions are room space in meters, so
 * walking, flying or snap-turning never looks like a gesture.
 *
 * <ul>
 *   <li><b>Blast</b>: grip + shove one hand forward (fast, roughly level, the way you're looking). Each hand re-arms
 *       once it slows down.</li>
 *   <li><b>Jump</b>: both grips, push both hands down fast together (pushing off the air).</li>
 *   <li><b>Shield</b>: both grips, both arms spread wide, held steady -> starts; ends on releasing a grip or bringing the
 *       hands together.</li>
 *   <li><b>Tornado</b>: both grips, sweep both hands sideways together (a big horizontal swipe).</li>
 * </ul>
 */
public final class AirGestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    public enum Type { BLAST, JUMP, SHIELD_START, SHIELD_STOP, TORNADO }

    public enum Hand { MAIN, OFF }

    /**
     * @param direction BLAST: room-space direction of the shove; JUMP/TORNADO: room-space horizontal look direction;
     *                  ZERO otherwise
     */
    public record Event(Type type, Hand hand, Vec direction) {}

    /**
     * @param gripHeld grip pressed (and the hand is free for bending)
     * @param pos      hand position, room space (m)
     * @param head     head position, room space (m)
     * @param look     head looking direction, room space (unit vector)
     */
    public record Sample(boolean gripHeld, Vec pos, Vec head, Vec look) {}

    public static final class Settings {
        public double pushSpeed = 2.2;             // m/s
        public int pushTicks = 2;                  // consecutive fast ticks
        public double pushAlignment = 0.6;         // cos between motion and the horizontal look direction
        public double pushMaxRise = 0.6;           // |vertical speed| / speed: a shove is roughly level
        public double rearmSpeed = 1.0;            // hand must slow below this before the next shove

        public double jumpSpeed = 2.0;             // downward m/s, each hand
        public double jumpDistance = 0.2;          // both hands travel at least this far down together
        public int jumpTicks = 2;

        public double shieldSpread = 0.95;         // distance between the hands (arms spread)
        public double shieldReach = 0.4;           // each hand at least this far from the head (horizontally)
        public double shieldCollapse = 0.6;        // hands closer than this -> stop
        public double shieldStillSpeed = 1.0;
        public int shieldHoldTicks = 6;
        public int shieldGraceTicks = 3;           // tolerate brief wobble before stopping

        public double sweepSpeed = 2.0;            // horizontal m/s, each hand
        public double sweepAlignment = 0.7;        // cos between the two hands' motion (same direction)
        public double sweepMaxForward = 0.6;       // |cos| between motion and look: must be sideways
        public double sweepMaxRise = 0.6;          // |vertical speed| / speed
        public double sweepDistance = 0.45;        // travelled together
        public int sweepTicks = 2;

        public int lockoutTicks = 12;              // after a jump/tornado: no new two-hand move, no shield start
    }

    private static final class HandState {
        Vec prevPos;
        int fastTicks;
        boolean armed = true;
    }

    private final Settings settings;
    private final HandState[] hands = {new HandState(), new HandState()};
    private int tick;
    private boolean shield;
    private int shieldHold, shieldLost;
    private int diveTicks, sweepTicks;
    private double diveDrop, sweepDist;
    private boolean diveDone, sweepDone;
    private int lastBigMoveTick = Integer.MIN_VALUE / 2;

    public AirGestureRecognizer() { this(new Settings()); }

    public AirGestureRecognizer(Settings settings) { this.settings = settings; }

    public boolean shieldActive() { return shield; }

    public List<Event> tick(Sample main, Sample off) {
        tick++;
        List<Event> out = new ArrayList<>(2);
        Sample[] samples = {main, off};
        Vec[] vel = new Vec[2];
        for (int i = 0; i < 2; i++) {
            HandState h = hands[i];
            vel[i] = h.prevPos == null ? Vec.ZERO : samples[i].pos().sub(h.prevPos).scale(1.0 / TICK_SECONDS);
        }
        Vec look = horizontal(main.look()).normalized();
        if (look.length() < 0.5) look = new Vec(0, 0, -1);

        boolean both = main.gripHeld() && off.gripHeld();
        boolean diving = both && -vel[0].y() >= settings.jumpSpeed && -vel[1].y() >= settings.jumpSpeed;
        boolean sweeping = both && isSweep(vel[0], vel[1], look);
        if (diving || sweeping) {           // two-hand moves in progress: not shoves
            for (HandState h : hands) {
                h.fastTicks = 0;
                h.armed = false;
            }
        }

        tickJump(diving, vel, look, out);
        tickSweep(sweeping, vel, look, out);
        tickShield(samples, vel, out);
        for (int i = 0; i < 2; i++) tickPush(i == 0 ? Hand.MAIN : Hand.OFF, hands[i], samples[i], vel[i], look, out);

        for (int i = 0; i < 2; i++) hands[i].prevPos = samples[i].pos();
        return out;
    }

    private boolean isSweep(Vec a, Vec b, Vec look) {
        Vec ha = horizontal(a), hb = horizontal(b);
        double sa = ha.length(), sb = hb.length();
        if (sa < settings.sweepSpeed || sb < settings.sweepSpeed) return false;
        if (Math.abs(a.y()) > settings.sweepMaxRise * a.length() || Math.abs(b.y()) > settings.sweepMaxRise * b.length()) return false;
        if (dot(ha, hb) / (sa * sb) < settings.sweepAlignment) return false;
        Vec avg = ha.add(hb).normalized();
        return Math.abs(dot(avg, look)) <= settings.sweepMaxForward;
    }

    private void tickPush(Hand hand, HandState h, Sample s, Vec v, Vec look, List<Event> out) {
        double speed = v.length();
        if (speed < settings.rearmSpeed) h.armed = true;
        boolean aligned = speed > 1e-6
                && dot(horizontal(v), look) / speed >= settings.pushAlignment
                && Math.abs(v.y()) <= settings.pushMaxRise * speed;
        if (s.gripHeld() && h.armed && speed >= settings.pushSpeed && aligned && !shield) h.fastTicks++;
        else h.fastTicks = 0;
        if (h.fastTicks >= settings.pushTicks) {
            out.add(new Event(Type.BLAST, hand, v.normalized()));
            h.armed = false;
            h.fastTicks = 0;
        }
    }

    private void tickJump(boolean diving, Vec[] v, Vec look, List<Event> out) {
        if (!diving) {
            diveTicks = 0;
            diveDrop = 0;
            diveDone = false;
            return;
        }
        diveTicks++;
        diveDrop += Math.min(-v[0].y(), -v[1].y()) * TICK_SECONDS;
        if (!diveDone && diveTicks >= settings.jumpTicks && diveDrop >= settings.jumpDistance
                && tick - lastBigMoveTick > settings.lockoutTicks) {
            diveDone = true;
            lastBigMoveTick = tick;
            out.add(new Event(Type.JUMP, Hand.MAIN, look));
        }
    }

    private void tickSweep(boolean sweeping, Vec[] v, Vec look, List<Event> out) {
        if (!sweeping) {
            sweepTicks = 0;
            sweepDist = 0;
            sweepDone = false;
            return;
        }
        sweepTicks++;
        sweepDist += Math.min(horizontal(v[0]).length(), horizontal(v[1]).length()) * TICK_SECONDS;
        if (!sweepDone && sweepTicks >= settings.sweepTicks && sweepDist >= settings.sweepDistance
                && tick - lastBigMoveTick > settings.lockoutTicks) {
            sweepDone = true;
            lastBigMoveTick = tick;
            if (shield) {
                shield = false;
                shieldHold = 0;
                out.add(new Event(Type.SHIELD_STOP, Hand.MAIN, Vec.ZERO));
            }
            out.add(new Event(Type.TORNADO, Hand.MAIN, look));
        }
    }

    private void tickShield(Sample[] s, Vec[] v, List<Event> out) {
        boolean both = s[0].gripHeld() && s[1].gripHeld();
        double spread = s[0].pos().sub(s[1].pos()).length();
        if (shield) {
            shieldLost = spread < settings.shieldCollapse ? shieldLost + 1 : 0;
            if (!both || shieldLost > settings.shieldGraceTicks) {
                shield = false;
                shieldHold = 0;
                out.add(new Event(Type.SHIELD_STOP, Hand.MAIN, Vec.ZERO));
            }
            return;
        }
        boolean pose = both && spread >= settings.shieldSpread
                && horizontal(s[0].pos().sub(s[0].head())).length() >= settings.shieldReach
                && horizontal(s[1].pos().sub(s[1].head())).length() >= settings.shieldReach
                && v[0].length() < settings.shieldStillSpeed && v[1].length() < settings.shieldStillSpeed;
        shieldHold = pose && tick - lastBigMoveTick > settings.lockoutTicks ? shieldHold + 1 : 0;
        if (shieldHold >= settings.shieldHoldTicks) {
            shield = true;
            shieldLost = 0;
            out.add(new Event(Type.SHIELD_START, Hand.MAIN, Vec.ZERO));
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
        diveTicks = sweepTicks = 0;
        diveDrop = sweepDist = 0;
        diveDone = sweepDone = false;
        return out;
    }

    private static double dot(Vec a, Vec b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }

    private static Vec horizontal(Vec v) { return new Vec(v.x(), 0, v.z()); }
}
