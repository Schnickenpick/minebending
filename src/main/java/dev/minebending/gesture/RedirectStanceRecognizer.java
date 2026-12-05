package dev.minebending.gesture;

import dev.minebending.gesture.LightningGestureRecognizer.Hand;
import dev.minebending.gesture.LightningGestureRecognizer.Sample;
import java.util.ArrayList;
import java.util.List;

/**
 * Lightning redirection stance (Iroh): both grips, the <b>catching hand</b> stretched out in front at chest/shoulder
 * height (pointing at the incoming bolt, not at the ground), the <b>other hand</b> down by the hip, held still a
 * moment. While the stance holds, the server lets another bender's bolt flow in through the catching hand and out of
 * the other one. The server decides whether it actually catches (timing, facing); this only reports the pose.
 *
 * <p>Distinct from the other fire poses: flamethrower uses one grip (this needs both), jets point both hands down
 * (the catching hand must not), lightning gathering keeps the hands together (these are far apart).
 *
 * <p>Pure logic, room space in meters, 20 ticks/s.
 */
public final class RedirectStanceRecognizer {
    public static final double TICK_SECONDS = LightningGestureRecognizer.TICK_SECONDS;

    public enum Type { STANCE_START, STANCE_STOP }

    /** @param hand the catching hand */
    public record Event(Type type, Hand hand) {}

    public static final class Settings {
        public double catchReach = 0.40;          // catching hand's horizontal distance from the head (arm out)
        public double catchMaxBelow = 0.50;       // no lower than this below the head (chest height or higher)
        public double catchMaxAbove = 0.30;       // and not raised high over the head
        public double catchMinDirY = -0.5;        // not pointing at the ground (that's the jets pose)
        public double lowBelow = 0.50;            // the other hand at least this far below the head (by the hip)
        public double handsApart = 0.40;          // hands clearly apart (not the lightning gathering pose)
        public double stillSpeed = 0.8;
        public int holdTicks = 5;
        public int graceTicks = 4;                // tolerate a brief wobble before the stance breaks
    }

    private final Settings settings;
    private Hand active, candidate;
    private int hold, lost;
    private Vec prevMain, prevOff;

    public RedirectStanceRecognizer() { this(new Settings()); }

    public RedirectStanceRecognizer(Settings settings) { this.settings = settings; }

    public Settings settings() { return settings; }

    /** The catching hand while the stance holds, else null. */
    public Hand active() { return active; }

    public List<Event> tick(Sample s) {
        List<Event> out = new ArrayList<>(1);
        double vMain = prevMain == null ? 0 : s.mainPos().sub(prevMain).length() / TICK_SECONDS;
        double vOff = prevOff == null ? 0 : s.offPos().sub(prevOff).length() / TICK_SECONDS;
        prevMain = s.mainPos();
        prevOff = s.offPos();

        if (active != null) {
            if (!s.mainGrip() || !s.offGrip()) {
                stop(out);
                return out;
            }
            lost = pose(s, active) ? 0 : lost + 1;
            if (lost > settings.graceTicks) stop(out);
            return out;
        }
        boolean still = vMain < settings.stillSpeed && vOff < settings.stillSpeed;
        Hand h = null;
        if (still && pose(s, Hand.MAIN)) h = Hand.MAIN;
        else if (still && pose(s, Hand.OFF)) h = Hand.OFF;
        hold = h == null ? 0 : h == candidate ? hold + 1 : 1;
        candidate = h;
        if (h != null && hold >= settings.holdTicks) {
            active = h;
            lost = 0;
            hold = 0;
            out.add(new Event(Type.STANCE_START, h));
        }
        return out;
    }

    private boolean pose(Sample s, Hand catching) {
        if (!s.mainGrip() || !s.offGrip()) return false;
        boolean main = catching == Hand.MAIN;
        Vec c = main ? s.mainPos() : s.offPos();
        Vec cDir = (main ? s.mainDir() : s.offDir()).normalized();
        Vec low = main ? s.offPos() : s.mainPos();
        Vec head = s.head();
        return horizontal(c.sub(head)) >= settings.catchReach
                && head.y() - c.y() <= settings.catchMaxBelow
                && c.y() - head.y() <= settings.catchMaxAbove
                && cDir.y() > settings.catchMinDirY
                && head.y() - low.y() >= settings.lowBelow
                && c.sub(low).length() >= settings.handsApart;
    }

    private void stop(List<Event> out) {
        out.add(new Event(Type.STANCE_STOP, active));
        active = null;
        candidate = null;
        hold = lost = 0;
    }

    /** Forget everything (VR off, element changed, lightning started). Returns STANCE_STOP if the stance was held. */
    public List<Event> reset() {
        List<Event> out = new ArrayList<>(1);
        if (active != null) stop(out);
        candidate = null;
        hold = lost = 0;
        prevMain = prevOff = null;
        return out;
    }

    private static double horizontal(Vec v) { return Math.sqrt(v.x() * v.x() + v.z() * v.z()); }
}
