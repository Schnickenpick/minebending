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
 * <p>Pure logic, room space in meters, 20 ticks/s, so it is unit-tested with simulated motion.
 */
public final class LightningGestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    public enum Stage { IDLE, GATHER, CHARGED, COCKED }

    public enum Type { GATHER_START, CHARGED, COCKED, STRIKE, FIZZLE, OVERLOAD }

    public enum Hand { MAIN, OFF }

    /** @param direction STRIKE: pointing direction of the striking hand (room space) */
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

        public double strikeSpeed = 3.0;
        public double strikeAlignment = 0.6;       // cos between motion and head-forward
        public int strikeTicks = 2;
        public double strikeTravel = 0.25;
        public int cockedTimeout = 30;             // strike within 1.5 s or overload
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

    public LightningGestureRecognizer() { this(new Settings()); }

    public LightningGestureRecognizer(Settings settings) { this.settings = settings; }

    public Settings settings() { return settings; }

    public Stage stage() { return stage; }

    /** 0..1 progress of the gather phase (for effects). */
    public double chargeProgress() {
        if (stage == Stage.CHARGED || stage == Stage.COCKED) return 1;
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

        switch (stage) {
            case IDLE -> idle(s, vMain, vOff, out);
            case GATHER -> gather(s, vMain, vOff, out);
            case CHARGED -> charged(s, fwd, out);
            case COCKED -> cocked(s, vMain, vOff, fwd, out);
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
            out.add(new Event(Type.CHARGED, Hand.MAIN, Vec.ZERO));
        }
    }

    private void charged(Sample s, Vec fwd, List<Event> out) {
        if ((!s.mainGrip() && !s.offGrip()) || stageTicks > settings.chargedTimeout) {
            overload(out);
            return;
        }
        double fMain = s.mainPos().sub(s.head()).dot(fwd);
        double fOff = s.offPos().sub(s.head()).dot(fwd);
        Hand cock = null;
        if (s.mainGrip() && fMain <= settings.cockForward && fOff >= fMain + settings.guideMargin) cock = Hand.MAIN;
        else if (s.offGrip() && fOff <= settings.cockForward && fMain >= fOff + settings.guideMargin) cock = Hand.OFF;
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
}
