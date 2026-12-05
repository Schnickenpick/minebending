package dev.minebending.gesture;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns VR hand motion into firebending moves. Pure logic (no Minecraft classes) so it is unit-tested with simulated
 * motion. Feed it one {@link Sample} per hand every client tick (20/s); positions are room space in meters, so
 * walking, flying or snap-turning never looks like a gesture.
 *
 * <ul>
 *   <li><b>Blast</b>: grip + punch (fast motion along the way the fist points). Each hand re-arms once it slows down,
 *       so alternating fists give a barrage.</li>
 *   <li><b>Flamethrower</b>: grip, arm stretched out, held steady -> starts; ends on grip release or pulling the arm in.</li>
 *   <li><b>Jets</b>: both grips, both hands pointing at the ground, held -> starts; ends when either stops.</li>
 *   <li><b>Nova</b>: both grips, slam both hands down together.</li>
 * </ul>
 */
public final class FireGestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    public enum Type { BLAST, FLAME_START, FLAME_STOP, JETS_START, JETS_STOP, NOVA }

    public enum Hand { MAIN, OFF }

    /** @param direction BLAST: direction of the punch motion (room space; VrBending rotates it into the world) */
    public record Event(Type type, Hand hand, Vec direction) {}

    /**
     * @param gripHeld grip pressed (and the hand is free for bending)
     * @param pos      hand position, room space (m)
     * @param dir      hand pointing direction, room space (unit vector)
     * @param head     head position, room space (m)
     */
    public record Sample(boolean gripHeld, Vec pos, Vec dir, Vec head) {}

    public static final class Settings {
        public double punchSpeed = 2.5;            // m/s
        public int punchTicks = 2;                 // consecutive fast ticks
        public double punchAlignment = 0.6;        // cos between motion and pointing direction
        public double rearmSpeed = 1.0;            // hand must slow below this before the next punch

        public double flameReach = 0.42;           // horizontal hand distance from the head (arm stretched out)
        public double flameRetract = 0.30;         // pulled in closer than this -> stop
        public double flameStillSpeed = 0.8;
        public int flameHoldTicks = 6;

        public double jetsPointDown = -0.65;       // dir.y below this = pointing at the ground
        public double jetsStillSpeed = 1.5;
        public int jetsHoldTicks = 4;
        public int jetsGraceTicks = 3;             // tolerate brief wobble before stopping
        public int jetsAfterNovaTicks = 12;

        public double novaSpeed = 2.0;             // downward m/s
        public double novaDistance = 0.25;         // each hand travels at least this far down
        public int novaMaxTickGap = 4;             // both hands within this many ticks
    }

    private static final class HandState {
        Vec prevPos;
        boolean prevGrip;
        int fastTicks;
        Vec punchVel = Vec.ZERO;      // summed motion of the current punch (its direction aims the blast)
        boolean armed = true;
        int stillExtendedTicks;
        // downward stroke tracking for the nova
        double strokeStartY = Double.NaN;
        double strokePeak;
        int strokeDoneTick = Integer.MIN_VALUE / 2;
        double strokeDrop;
    }

    private final Settings settings;
    private final HandState[] hands = {new HandState(), new HandState()};
    private int tick;
    private Hand flameHand;
    private boolean jets;
    private int jetsHold, jetsLost;
    private int lastNovaTick = Integer.MIN_VALUE / 2;

    public FireGestureRecognizer() { this(new Settings()); }

    public FireGestureRecognizer(Settings settings) { this.settings = settings; }

    public boolean jetsActive() { return jets; }

    public Hand flameHand() { return flameHand; }

    public List<Event> tick(Sample main, Sample off) {
        tick++;
        List<Event> out = new ArrayList<>(2);
        Sample[] samples = {main, off};
        Vec[] vel = new Vec[2];
        for (int i = 0; i < 2; i++) {
            HandState h = hands[i];
            vel[i] = h.prevPos == null ? Vec.ZERO : samples[i].pos().sub(h.prevPos).scale(1.0 / TICK_SECONDS);
            trackStroke(h, samples[i], vel[i]);
        }

        // both hands driving down together = a slam in progress: that's a nova, not two punches
        boolean slamming = main.gripHeld() && off.gripHeld()
                && -vel[0].y() >= settings.novaSpeed * 0.8 && -vel[1].y() >= settings.novaSpeed * 0.8;
        if (slamming) {
            for (HandState h : hands) {
                h.fastTicks = 0;
                h.armed = false;
            }
        }

        tickNova(samples, out);
        tickJets(samples, vel, out);
        for (int i = 0; i < 2; i++) {
            Hand hand = i == 0 ? Hand.MAIN : Hand.OFF;
            tickFlame(hand, hands[i], samples[i], vel[i], out);
            tickPunch(hand, hands[i], samples[i], vel[i], out);
        }

        for (int i = 0; i < 2; i++) {
            hands[i].prevPos = samples[i].pos();
            hands[i].prevGrip = samples[i].gripHeld();
        }
        return out;
    }

    private void tickPunch(Hand hand, HandState h, Sample s, Vec v, List<Event> out) {
        double speed = v.length();
        if (speed < settings.rearmSpeed) h.armed = true;
        boolean aligned = speed > 1e-6 && dot(v, s.dir()) / speed >= settings.punchAlignment;
        if (s.gripHeld() && h.armed && speed >= settings.punchSpeed && aligned) {
            h.fastTicks++;
            h.punchVel = h.punchVel.add(v);
        } else {
            h.fastTicks = 0;
            h.punchVel = Vec.ZERO;
        }
        if (h.fastTicks >= settings.punchTicks && !jets && flameHand != hand) {
            // aim along the punch itself: a fist makes the controller point upwards, the motion doesn't
            out.add(new Event(Type.BLAST, hand, h.punchVel.normalized()));
            h.punchVel = Vec.ZERO;
            h.armed = false;
            h.fastTicks = 0;
        }
    }

    private void tickFlame(Hand hand, HandState h, Sample s, Vec v, List<Event> out) {
        double reach = horizontal(s.pos().sub(s.head()));
        if (flameHand == hand) {
            if (!s.gripHeld() || reach < settings.flameRetract || jets) {
                flameHand = null;
                h.stillExtendedTicks = 0;
                out.add(new Event(Type.FLAME_STOP, hand, Vec.ZERO));
            }
            return;
        }
        boolean steady = s.gripHeld() && reach >= settings.flameReach && v.length() < settings.flameStillSpeed;
        h.stillExtendedTicks = steady ? h.stillExtendedTicks + 1 : 0;
        if (h.stillExtendedTicks >= settings.flameHoldTicks && flameHand == null && !jets) {
            flameHand = hand;
            out.add(new Event(Type.FLAME_START, hand, s.dir().normalized()));
        }
    }

    private void tickJets(Sample[] s, Vec[] v, List<Event> out) {
        boolean pose = s[0].gripHeld() && s[1].gripHeld()
                && s[0].dir().normalized().y() < settings.jetsPointDown && s[1].dir().normalized().y() < settings.jetsPointDown;
        if (jets) {
            boolean released = !s[0].gripHeld() || !s[1].gripHeld();
            jetsLost = pose ? 0 : jetsLost + 1;
            if (released || jetsLost > settings.jetsGraceTicks) {
                jets = false;
                jetsHold = 0;
                out.add(new Event(Type.JETS_STOP, Hand.MAIN, Vec.ZERO));
            }
            return;
        }
        boolean calm = v[0].length() < settings.jetsStillSpeed && v[1].length() < settings.jetsStillSpeed;
        jetsHold = pose && calm && tick - lastNovaTick > settings.jetsAfterNovaTicks ? jetsHold + 1 : 0;
        if (jetsHold >= settings.jetsHoldTicks) {
            jets = true;
            jetsLost = 0;
            if (flameHand != null) {
                out.add(new Event(Type.FLAME_STOP, flameHand, Vec.ZERO));
                flameHand = null;
            }
            out.add(new Event(Type.JETS_START, Hand.MAIN, Vec.ZERO));
        }
    }

    /** Track fast downward strokes per hand; a finished stroke is remembered for the nova check. */
    private void trackStroke(HandState h, Sample s, Vec v) {
        boolean down = s.gripHeld() && -v.y() >= settings.novaSpeed;
        if (down) {
            if (Double.isNaN(h.strokeStartY)) h.strokeStartY = h.prevPos != null ? h.prevPos.y() : s.pos().y();
            h.strokePeak = Math.max(h.strokePeak, -v.y());
        } else if (!Double.isNaN(h.strokeStartY)) {
            h.strokeDrop = h.strokeStartY - s.pos().y();
            h.strokeDoneTick = tick;
            h.strokeStartY = Double.NaN;
            h.strokePeak = 0;
        }
    }

    private void tickNova(Sample[] s, List<Event> out) {
        HandState a = hands[0], b = hands[1];
        boolean bothDone = a.strokeDoneTick > lastNovaTick && b.strokeDoneTick > lastNovaTick
                && Math.max(a.strokeDoneTick, b.strokeDoneTick) == tick
                && Math.abs(a.strokeDoneTick - b.strokeDoneTick) <= settings.novaMaxTickGap
                && a.strokeDrop >= settings.novaDistance && b.strokeDrop >= settings.novaDistance;
        if (bothDone && !jets) {
            lastNovaTick = tick;
            if (flameHand != null) {
                out.add(new Event(Type.FLAME_STOP, flameHand, Vec.ZERO));
                flameHand = null;
            }
            out.add(new Event(Type.NOVA, Hand.MAIN, Vec.ZERO));
        }
    }

    /** Forget everything (VR off, element changed). Returns stop events for anything that was running. */
    public List<Event> reset() {
        List<Event> out = new ArrayList<>(2);
        if (flameHand != null) out.add(new Event(Type.FLAME_STOP, flameHand, Vec.ZERO));
        if (jets) out.add(new Event(Type.JETS_STOP, Hand.MAIN, Vec.ZERO));
        hands[0] = new HandState();
        hands[1] = new HandState();
        flameHand = null;
        jets = false;
        jetsHold = jetsLost = 0;
        return out;
    }

    private static double dot(Vec a, Vec b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }

    private static double horizontal(Vec v) { return Math.sqrt(v.x() * v.x() + v.z() * v.z()); }
}
