package dev.minebending.gesture;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns VR hand motion into airbending moves. Pure logic (no Minecraft classes) so it is unit-tested with simulated
 * motion. Feed it one {@link Sample} per hand every client tick (20/s); positions are room space in meters, so
 * walking, flying or snap-turning never looks like a gesture.
 *
 * <ul>
 *   <li><b>Blast</b>: grip + shove one hand forward (fast, straight, roughly level, the way you're looking). Each hand
 *       re-arms once it slows down.</li>
 *   <li><b>Jump</b>: both grips, push both hands down fast together (pushing off the air).</li>
 *   <li><b>Shield</b>: both grips, both arms spread wide, held steady -> starts; ends on releasing a grip or bringing the
 *       hands together.</li>
 *   <li><b>Tornado</b> (channelled): both grips, both hands circling horizontally (stirring a big whirlwind). After
 *       about a second of smooth circling the tornado spawns; it lives while you keep circling and ends when you stop
 *       or let go. Sharp direction changes don't count as circling (same idea as lightning's gather).</li>
 * </ul>
 */
public final class AirGestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    public enum Type { BLAST, JUMP, SHIELD_START, SHIELD_STOP, TORNADO, TORNADO_STOP }

    public enum Hand { MAIN, OFF }

    /**
     * @param direction BLAST: room-space direction of the shove; JUMP/TORNADO: room-space horizontal look direction
     *                  (the server steers a channelled tornado with the player's look); ZERO otherwise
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
        public double pushMaxTurn = 0.35;          // rad over the last two ticks: a shove is straight, a circle curves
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

        public double circleMinSpeed = 0.5;        // m/s horizontal, each hand: slower counts as stopping
        public double circleMaxSpeed = 4.5;        // faster is flailing
        public double circleMaxRise = 0.75;        // |vertical speed| / speed: circles are (roughly) horizontal
        public double circleMinTurn = 0.05;        // rad/tick each hand must curve (a straight line isn't circling)
        public double circleMaxTurn = 0.8;         // rad/tick; sharper (reversals, jerks) doesn't count
        public int circleStartTicks = 16;          // circling ticks before the tornado spawns (~0.8 s)
        public double circleStartTurn = 1.5 * Math.PI;  // each hand's path turned this much (3/4 of a circle)
        public int circleGraceTicks = 8;           // breaks in the circling tolerated (start and channel)

        public int lockoutTicks = 12;              // after a jump/tornado: no new two-hand move, no shield start
    }

    private static final class HandState {
        Vec prevPos;
        Vec prevVel;
        double lastBend;
        int fastTicks;
        boolean armed = true;
    }

    private final Settings settings;
    private final HandState[] hands = {new HandState(), new HandState()};
    private int tick;
    private boolean shield;
    private int shieldHold, shieldLost;
    private int diveTicks;
    private double diveDrop;
    private boolean diveDone;
    private boolean tornado;                       // channelling
    private int circleTicks, circleMiss;
    private double turnMain, turnOff;
    private int lastBigMoveTick = Integer.MIN_VALUE / 2;

    public AirGestureRecognizer() { this(new Settings()); }

    public AirGestureRecognizer(Settings settings) { this.settings = settings; }

    public boolean shieldActive() { return shield; }

    public boolean tornadoActive() { return tornado; }

    /** 0..1 progress of the circling before a tornado spawns (for effects/haptics). */
    public double tornadoProgress() {
        if (tornado) return 1;
        double turn = Math.min(turnMain, turnOff) / settings.circleStartTurn;
        return Math.max(0, Math.min(1, Math.min((double) circleTicks / settings.circleStartTicks, turn)));
    }

    public List<Event> tick(Sample main, Sample off) {
        tick++;
        List<Event> out = new ArrayList<>(2);
        Sample[] samples = {main, off};
        Vec[] vel = new Vec[2];
        double[] turn = new double[2];      // horizontal turning of the hand's path this tick (for circling)
        double[] bend = new double[2];      // 3D turning (a shove must be straight)
        for (int i = 0; i < 2; i++) {
            HandState h = hands[i];
            vel[i] = h.prevPos == null ? Vec.ZERO : samples[i].pos().sub(h.prevPos).scale(1.0 / TICK_SECONDS);
            Vec pv = h.prevVel;
            if (pv != null && horizontal(pv).length() >= settings.circleMinSpeed
                    && horizontal(vel[i]).length() >= settings.circleMinSpeed) {
                turn[i] = angle(horizontal(pv), horizontal(vel[i]));
            }
            if (pv != null && pv.length() >= settings.circleMinSpeed && vel[i].length() >= settings.circleMinSpeed) {
                bend[i] = angle(pv, vel[i]);
            }
        }
        Vec look = horizontal(main.look()).normalized();
        if (look.length() < 0.5) look = new Vec(0, 0, -1);

        boolean both = main.gripHeld() && off.gripHeld();
        boolean diving = both && -vel[0].y() >= settings.jumpSpeed && -vel[1].y() >= settings.jumpSpeed;
        boolean circling = both && isCircling(vel[0], turn[0]) && isCircling(vel[1], turn[1]);
        if (diving || tornado || (both && circleTicks >= 2)) {     // two-hand moves in progress: not shoves
            for (HandState h : hands) {
                h.fastTicks = 0;
                h.armed = false;
            }
        }

        tickJump(diving, vel, look, out);
        tickTornado(both, circling, turn, look, out);
        tickShield(samples, vel, out);
        for (int i = 0; i < 2; i++) {
            HandState h = hands[i];
            tickPush(i == 0 ? Hand.MAIN : Hand.OFF, h, samples[i], vel[i], look, bend[i] + h.lastBend, out);
            h.lastBend = bend[i];
        }

        for (int i = 0; i < 2; i++) {
            hands[i].prevPos = samples[i].pos();
            hands[i].prevVel = vel[i];
        }
        return out;
    }

    /** One hand moving along a horizontal curve at a stirring pace. */
    private boolean isCircling(Vec v, double turn) {
        double speed = v.length();
        return horizontal(v).length() >= settings.circleMinSpeed && speed <= settings.circleMaxSpeed
                && Math.abs(v.y()) <= settings.circleMaxRise * speed
                && turn >= settings.circleMinTurn && turn <= settings.circleMaxTurn;
    }

    private void tickPush(Hand hand, HandState h, Sample s, Vec v, Vec look, double recentBend, List<Event> out) {
        double speed = v.length();
        if (speed < settings.rearmSpeed) h.armed = true;
        boolean aligned = speed > 1e-6
                && dot(horizontal(v), look) / speed >= settings.pushAlignment
                && Math.abs(v.y()) <= settings.pushMaxRise * speed;
        boolean straight = recentBend <= settings.pushMaxTurn;
        if (s.gripHeld() && h.armed && speed >= settings.pushSpeed && aligned && straight && !shield && !tornado) h.fastTicks++;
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
        if (!diveDone && !tornado && diveTicks >= settings.jumpTicks && diveDrop >= settings.jumpDistance
                && tick - lastBigMoveTick > settings.lockoutTicks) {
            diveDone = true;
            lastBigMoveTick = tick;
            out.add(new Event(Type.JUMP, Hand.MAIN, look));
        }
    }

    /**
     * Stirring: accumulate smooth horizontal turning of both hands; enough of it spawns the tornado, which then lives
     * as long as the circling goes on (short breaks are tolerated).
     */
    private void tickTornado(boolean both, boolean circling, double[] turn, Vec look, List<Event> out) {
        if (tornado) {
            circleMiss = circling ? 0 : circleMiss + 1;
            if (!both || circleMiss > settings.circleGraceTicks) {
                tornado = false;
                resetCircle();
                lastBigMoveTick = tick;
                out.add(new Event(Type.TORNADO_STOP, Hand.MAIN, Vec.ZERO));
            }
            return;
        }
        if (!both) {
            resetCircle();
            return;
        }
        if (circling) {
            circleTicks++;
            circleMiss = 0;
            turnMain += turn[0];
            turnOff += turn[1];
        } else if (circleTicks > 0 && ++circleMiss > settings.circleGraceTicks) {
            resetCircle();
        }
        if (circleTicks >= settings.circleStartTicks && turnMain >= settings.circleStartTurn
                && turnOff >= settings.circleStartTurn && tick - lastBigMoveTick > settings.lockoutTicks) {
            tornado = true;
            circleMiss = 0;
            lastBigMoveTick = tick;
            if (shield) {
                shield = false;
                shieldHold = 0;
                out.add(new Event(Type.SHIELD_STOP, Hand.MAIN, Vec.ZERO));
            }
            out.add(new Event(Type.TORNADO, Hand.MAIN, look));
        }
    }

    private void resetCircle() {
        circleTicks = circleMiss = 0;
        turnMain = turnOff = 0;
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
        shieldHold = pose && !tornado && tick - lastBigMoveTick > settings.lockoutTicks ? shieldHold + 1 : 0;
        if (shieldHold >= settings.shieldHoldTicks) {
            shield = true;
            shieldLost = 0;
            out.add(new Event(Type.SHIELD_START, Hand.MAIN, Vec.ZERO));
        }
    }

    /** Forget everything (VR off, element changed). Returns stop events for anything that was running. */
    public List<Event> reset() {
        List<Event> out = new ArrayList<>(2);
        if (shield) out.add(new Event(Type.SHIELD_STOP, Hand.MAIN, Vec.ZERO));
        if (tornado) out.add(new Event(Type.TORNADO_STOP, Hand.MAIN, Vec.ZERO));
        hands[0] = new HandState();
        hands[1] = new HandState();
        shield = false;
        tornado = false;
        shieldHold = shieldLost = 0;
        diveTicks = 0;
        diveDrop = 0;
        diveDone = false;
        resetCircle();
        return out;
    }

    private static double angle(Vec a, Vec b) {
        double la = a.length(), lb = b.length();
        if (la < 1e-6 || lb < 1e-6) return 0;
        return Math.acos(Math.max(-1, Math.min(1, a.dot(b) / (la * lb))));
    }

    private static double dot(Vec a, Vec b) { return a.x() * b.x() + a.y() * b.y() + a.z() * b.z(); }

    private static Vec horizontal(Vec v) { return new Vec(v.x(), 0, v.z()); }
}
