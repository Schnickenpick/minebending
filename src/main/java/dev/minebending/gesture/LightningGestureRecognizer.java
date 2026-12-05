package dev.minebending.gesture;

import java.util.ArrayList;
import java.util.List;

/**
 * Lightning generation, the hardest firebending move. A precise sequence, like in the show:
 * <ol>
 *   <li><b>Gather</b>: both grips, hands together in front of the body, held still a moment; then move both hands in
 *       slow, flowing circles. Jerky or stopping breaks the flow (harmless fizzle).</li>
 *   <li><b>Charged</b>: after enough clean circling (each hand at least one full turn), the energy is ready.</li>
 *   <li><b>Pull back</b>: draw the shooting hand back beside your head; the other hand stays in front.</li>
 *   <li><b>Strike</b>: jab the shooting hand forward fast, like poking the air. The bolt follows the fingers.</li>
 * </ol>
 * Holding a full charge too long, or fumbling after it is charged, <b>overloads</b> (the server shocks the bender).
 *
 * <p>Other ways to spend a full charge (while CHARGED or COCKED):
 * <ul>
 *   <li><b>Call down</b> (thunderstorm only, {@link Settings#storm}): raise one hand straight up above the head and
 *       hold it there a moment (RAISED), then slam it down fast, pointing at the target spot (CALL_DOWN; direction =
 *       the hand's pointing direction at the end of the slam).</li>
 *   <li><b>Burst</b>: both grips, slam both hands down together (BURST): a controlled discharge into everything
 *       around the bender.</li>
 * </ul>
 *
 * <p>Pure logic, room space in meters, 20 ticks/s, so it is unit-tested with simulated motion.
 */
public final class LightningGestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    public enum Stage { IDLE, GATHER, CHARGED, COCKED, RAISED }

    public enum Type { GATHER_START, CHARGED, COCKED, STRIKE, FIZZLE, OVERLOAD, RAISED, CALL_DOWN, BURST }

    public enum Hand { MAIN, OFF }

    /** @param direction STRIKE / CALL_DOWN: pointing direction of the hand (room space) */
    public record Event(Type type, Hand hand, Vec direction) {}

    /**
     * @param headForward the way the head faces (room space; only its horizontal part is used)
     */
    public record Sample(boolean mainGrip, Vec mainPos, Vec mainDir, boolean offGrip, Vec offPos, Vec offDir,
                         Vec head, Vec headForward) {}

    public static final class Settings {
        public double startDistance = 0.30;        // hands this close together to begin
        public double startStillSpeed = 0.6;
        public int startTicks = 4;
        public double startBelowHead = 0.15;       // hands at least this far below the head (chest/stomach)

        public double flowMinSpeed = 0.3;          // m/s: slower counts as stopping
        public double flowMaxSpeed = 2.8;          // faster is jerky
        public double erraticSpeed = 4.5;          // a hand this fast while gathering breaks it at once
        public int chargeTicks = 30;               // flowing ticks needed (halved in a thunderstorm by the caller)
        public double minTurn = 2 * Math.PI;       // each hand's path must turn at least one full circle
        public int stallTicks = 10;                // both hands nearly still this long = flow broken
        public int gatherTimeout = 120;

        public double cockForward = 0.05;          // hand's forward offset from the head at most this (pulled back)
        public double guideMargin = 0.10;          // the other hand must stay this much further forward
        public int chargedTimeout = 60;            // pull back within 3 s or overload
        public double cockMaxAbove = 0.10;         // a hand higher than this above the head is raised, not pulled back

        public double strikeSpeed = 3.0;
        public double strikeAlignment = 0.6;       // cos between motion and head-forward
        public int strikeTicks = 2;
        public double strikeTravel = 0.25;
        public int cockedTimeout = 30;             // strike within 1.5 s or overload

        public boolean storm;                      // call down only works in a thunderstorm (set by the caller)
        public double raiseAbove = 0.20;           // hand at least this far above the head = raised to the sky
        public double raiseMaxReach = 0.45;        // ...and roughly straight up (horizontal distance from the head)
        public int raiseTicks = 3;
        public int raisedTimeout = 40;             // bring it down within 2 s or overload
        public double callSpeed = 2.5;             // downward m/s of the slam that calls the bolt
        public int callTicks = 2;
        public double callDrop = 0.40;             // the hand drops at least this far from its highest point

        public double burstSpeed = 2.8;            // m/s down: faster than the fastest clean circling (flowMaxSpeed)
        public double burstDrop = 0.30;            // each hand travels at least this far down at that speed
        public int burstMaxTickGap = 4;            // both hands within this many ticks
    }

    private final Settings settings;
    private Stage stage = Stage.IDLE;
    private int stageTicks;
    private int startHold;
    private Vec prevMain, prevOff, prevVelMain, prevVelOff;
    private double turnMain, turnOff;
    private int flowTicks, stallCount;
    private Hand cockedHand;
    private double cockedForward;
    private int strikeFast;
    private boolean needsRelease;                  // after a strike/fizzle/overload: let go of the grips first
    private int ticks;
    private Hand raiseCandidate, raisedHand;
    private int raiseHold, callFast;
    private double raisedPeak;
    private final DownStroke strokeMain = new DownStroke(), strokeOff = new DownStroke();

    public LightningGestureRecognizer() { this(new Settings()); }

    public LightningGestureRecognizer(Settings settings) { this.settings = settings; }

    public Settings settings() { return settings; }

    public Stage stage() { return stage; }

    /** 0..1 progress of the gather phase (for effects). */
    public double chargeProgress() {
        if (stage == Stage.CHARGED || stage == Stage.COCKED || stage == Stage.RAISED) return 1;
        if (stage != Stage.GATHER) return 0;
        double turn = Math.min(turnMain, turnOff) / settings.minTurn;
        return Math.min(1, Math.min((double) flowTicks / settings.chargeTicks, turn));
    }

    public List<Event> tick(Sample s) {
        List<Event> out = new ArrayList<>(1);
        Vec vMain = prevMain == null ? Vec.ZERO : s.mainPos().sub(prevMain).scale(1 / TICK_SECONDS);
        Vec vOff = prevOff == null ? Vec.ZERO : s.offPos().sub(prevOff).scale(1 / TICK_SECONDS);
        Vec fwd = flat(s.headForward());
        stageTicks++;
        ticks++;
        if (prevMain != null) strokeMain.update(s.mainGrip(), s.mainPos().y(), prevMain.y(), vMain.y(), settings.burstSpeed, ticks);
        if (prevOff != null) strokeOff.update(s.offGrip(), s.offPos().y(), prevOff.y(), vOff.y(), settings.burstSpeed, ticks);

        switch (stage) {
            case IDLE -> idle(s, vMain, vOff, out);
            case GATHER -> gather(s, vMain, vOff, out);
            case CHARGED -> charged(s, vMain, vOff, fwd, out);
            case COCKED -> cocked(s, vMain, vOff, fwd, out);
            case RAISED -> raised(s, vMain, vOff, out);
        }

        prevMain = s.mainPos();
        prevOff = s.offPos();
        prevVelMain = vMain;
        prevVelOff = vOff;
        return out;
    }

    private void idle(Sample s, Vec vMain, Vec vOff, List<Event> out) {
        if (!s.mainGrip() || !s.offGrip()) needsRelease = false;
        boolean together = !needsRelease && s.mainGrip() && s.offGrip()
                && s.mainPos().sub(s.offPos()).length() <= settings.startDistance
                && vMain.length() < settings.startStillSpeed && vOff.length() < settings.startStillSpeed
                && s.head().y() - s.mainPos().y() >= settings.startBelowHead
                && s.head().y() - s.offPos().y() >= settings.startBelowHead;
        startHold = together ? startHold + 1 : 0;
        if (startHold >= settings.startTicks) {
            enter(Stage.GATHER);
            turnMain = turnOff = 0;
            flowTicks = stallCount = 0;
            out.add(new Event(Type.GATHER_START, Hand.MAIN, Vec.ZERO));
        }
    }

    private void gather(Sample s, Vec vMain, Vec vOff, List<Event> out) {
        if (!s.mainGrip() || !s.offGrip()
                || vMain.length() > settings.erraticSpeed || vOff.length() > settings.erraticSpeed
                || stageTicks > settings.gatherTimeout) {
            fizzle(out);
            return;
        }
        double sm = vMain.length(), so = vOff.length();
        boolean flowing = sm >= settings.flowMinSpeed && sm <= settings.flowMaxSpeed
                && so >= settings.flowMinSpeed && so <= settings.flowMaxSpeed;
        if (flowing) {
            flowTicks++;
            turnMain += smoothTurn(prevVelMain, vMain);
            turnOff += smoothTurn(prevVelOff, vOff);
        }
        stallCount = sm < settings.flowMinSpeed * 0.6 && so < settings.flowMinSpeed * 0.6 ? stallCount + 1 : 0;
        if (stallCount > settings.stallTicks) {
            fizzle(out);
            return;
        }
        if (flowTicks >= settings.chargeTicks && turnMain >= settings.minTurn && turnOff >= settings.minTurn) {
            enter(Stage.CHARGED);
            strokeMain.reset();             // circling strokes from the gather don't count as a burst slam
            strokeOff.reset();
            raiseHold = 0;
            raiseCandidate = null;
            out.add(new Event(Type.CHARGED, Hand.MAIN, Vec.ZERO));
        }
    }

    private void charged(Sample s, Vec vMain, Vec vOff, Vec fwd, List<Event> out) {
        if ((!s.mainGrip() && !s.offGrip()) || stageTicks > settings.chargedTimeout) {
            overload(out);
            return;
        }
        if (burst(s, out) || raise(s, out)) return;
        double fMain = s.mainPos().sub(s.head()).dot(fwd);
        double fOff = s.offPos().sub(s.head()).dot(fwd);
        Hand cock = null;
        if (s.mainGrip() && fMain <= settings.cockForward && fOff >= fMain + settings.guideMargin && canCock(s, s.mainPos(), vMain)) {
            cock = Hand.MAIN;
        } else if (s.offGrip() && fOff <= settings.cockForward && fMain >= fOff + settings.guideMargin && canCock(s, s.offPos(), vOff)) {
            cock = Hand.OFF;
        }
        if (cock != null) {
            cockedHand = cock;
            cockedForward = cock == Hand.MAIN ? fMain : fOff;
            strikeFast = 0;
            enter(Stage.COCKED);
            out.add(new Event(Type.COCKED, cock, Vec.ZERO));
        }
    }

    private void cocked(Sample s, Vec vMain, Vec vOff, Vec fwd, List<Event> out) {
        boolean main = cockedHand == Hand.MAIN;
        boolean grip = main ? s.mainGrip() : s.offGrip();
        if (!grip || stageTicks > settings.cockedTimeout) {
            overload(out);
            return;
        }
        if (burst(s, out) || raise(s, out)) return;
        Vec v = main ? vMain : vOff;
        Vec pos = main ? s.mainPos() : s.offPos();
        double speed = v.length();
        boolean jab = speed >= settings.strikeSpeed && v.dot(fwd) / speed >= settings.strikeAlignment;
        strikeFast = jab ? strikeFast + 1 : 0;
        double travel = pos.sub(s.head()).dot(fwd) - cockedForward;
        if (strikeFast >= settings.strikeTicks && travel >= settings.strikeTravel) {
            Vec dir = (main ? s.mainDir() : s.offDir()).normalized();
            enter(Stage.IDLE);
            startHold = 0;
            needsRelease = true;
            out.add(new Event(Type.STRIKE, cockedHand, dir));
        }
    }

    /** A pulled-back hand is beside the head: not raised over it, not in the middle of a slam. */
    private boolean canCock(Sample s, Vec pos, Vec v) {
        return pos.y() - s.head().y() <= settings.cockMaxAbove && -v.y() < settings.burstSpeed * 0.7;
    }

    /** Both hands just finished a fast downward stroke together: discharge. */
    private boolean burst(Sample s, List<Event> out) {
        if (!s.mainGrip() || !s.offGrip()) return false;
        DownStroke a = strokeMain, b = strokeOff;
        boolean both = Math.max(a.doneTick, b.doneTick) == ticks
                && Math.abs(a.doneTick - b.doneTick) <= settings.burstMaxTickGap
                && a.drop >= settings.burstDrop && b.drop >= settings.burstDrop;
        if (!both) return false;
        enter(Stage.IDLE);
        startHold = 0;
        needsRelease = true;
        out.add(new Event(Type.BURST, Hand.MAIN, Vec.ZERO));
        return true;
    }

    /** Thunderstorm only: one hand held straight up above the head reaches for the sky. */
    private boolean raise(Sample s, List<Event> out) {
        if (!settings.storm) return false;
        Hand h = null;
        if (s.mainGrip() && raisedPose(s, s.mainPos())) h = Hand.MAIN;
        else if (s.offGrip() && raisedPose(s, s.offPos())) h = Hand.OFF;
        raiseHold = h == null ? 0 : h == raiseCandidate ? raiseHold + 1 : 1;
        raiseCandidate = h;
        if (h == null || raiseHold < settings.raiseTicks) return false;
        raisedHand = h;
        raisedPeak = (h == Hand.MAIN ? s.mainPos() : s.offPos()).y();
        callFast = 0;
        raiseHold = 0;
        raiseCandidate = null;
        enter(Stage.RAISED);
        out.add(new Event(Type.RAISED, h, Vec.ZERO));
        return true;
    }

    private boolean raisedPose(Sample s, Vec pos) {
        Vec d = pos.sub(s.head());
        return d.y() >= settings.raiseAbove && Math.sqrt(d.x() * d.x() + d.z() * d.z()) <= settings.raiseMaxReach;
    }

    /** Hand up in the storm: slam it down fast to call the bolt where it points. */
    private void raised(Sample s, Vec vMain, Vec vOff, List<Event> out) {
        boolean main = raisedHand == Hand.MAIN;
        if (!(main ? s.mainGrip() : s.offGrip()) || stageTicks > settings.raisedTimeout) {
            cockedHand = raisedHand;
            overload(out);
            return;
        }
        Vec pos = main ? s.mainPos() : s.offPos();
        Vec v = main ? vMain : vOff;
        raisedPeak = Math.max(raisedPeak, pos.y());
        callFast = -v.y() >= settings.callSpeed ? callFast + 1 : 0;
        if (callFast >= settings.callTicks && raisedPeak - pos.y() >= settings.callDrop) {
            Vec dir = (main ? s.mainDir() : s.offDir()).normalized();
            enter(Stage.IDLE);
            startHold = 0;
            needsRelease = true;
            out.add(new Event(Type.CALL_DOWN, raisedHand, dir));
        }
    }

    private void fizzle(List<Event> out) {
        needsRelease = true;
        enter(Stage.IDLE);
        startHold = 0;
        out.add(new Event(Type.FIZZLE, Hand.MAIN, Vec.ZERO));
    }

    private void overload(List<Event> out) {
        needsRelease = true;
        enter(Stage.IDLE);
        startHold = 0;
        out.add(new Event(Type.OVERLOAD, cockedHand != null ? cockedHand : Hand.MAIN, Vec.ZERO));
    }

    private void enter(Stage next) {
        stage = next;
        stageTicks = 0;
    }

    /** Abort (VR off, element changed). Returns FIZZLE if something was in progress. */
    public List<Event> reset() {
        List<Event> out = new ArrayList<>(1);
        if (stage != Stage.IDLE) out.add(new Event(Type.FIZZLE, Hand.MAIN, Vec.ZERO));
        stage = Stage.IDLE;
        stageTicks = startHold = 0;
        prevMain = prevOff = prevVelMain = prevVelOff = null;
        strokeMain.reset();
        strokeOff.reset();
        raiseHold = 0;
        raiseCandidate = null;
        return out;
    }

    /** Turning between two ticks; sharp direction changes (reversals) don't count as circling. */
    private static double smoothTurn(Vec a, Vec b) {
        double angle = angle(a, b);
        return angle <= 0.8 ? angle : 0;
    }

    private static double angle(Vec a, Vec b) {
        if (a == null) return 0;
        double la = a.length(), lb = b.length();
        if (la < 1e-6 || lb < 1e-6) return 0;
        return Math.acos(Math.max(-1, Math.min(1, a.dot(b) / (la * lb))));
    }

    private static Vec flat(Vec v) {
        Vec f = new Vec(v.x(), 0, v.z()).normalized();
        return f.length() < 1e-6 ? new Vec(0, 0, -1) : f;
    }

    /** One hand's fast downward stroke; when it ends: how far it went and on which tick. */
    private static final class DownStroke {
        double startY = Double.NaN;
        int doneTick = Integer.MIN_VALUE / 2;
        double drop;

        void update(boolean grip, double y, double prevY, double vy, double speed, int tick) {
            if (grip && -vy >= speed) {
                if (Double.isNaN(startY)) startY = prevY;
            } else if (!Double.isNaN(startY)) {
                drop = startY - y;
                doneTick = tick;
                startY = Double.NaN;
            }
        }

        void reset() {
            startY = Double.NaN;
            doneTick = Integer.MIN_VALUE / 2;
            drop = 0;
        }
    }
}
