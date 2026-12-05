package dev.minebending.gesture;

import java.util.ArrayList;
import java.util.List;

/**
 * VR glider control (Aang's glider staff). Pure logic, room space in meters, 20 ticks/s, unit-tested with simulated
 * motion. Works without grips: the glider hand isn't free for bending anyway.
 *
 * <ul>
 *   <li><b>Open</b>: holding the glider, airborne for a moment (jumped or falling), spread both arms wide -> glide.</li>
 *   <li><b>Close</b>: while gliding, bring the arms in (hands close together) -> stop gliding. Only after the arms were
 *       spread during this glide, so a glide started with the jump button isn't closed by relaxed arms.</li>
 *   <li><b>Boost</b> (the caller only sends it for airbenders): while gliding, push both hands back fast together.</li>
 * </ul>
 */
public final class GliderGestureRecognizer {
    public static final double TICK_SECONDS = 0.05;

    public enum Type { OPEN, CLOSE, BOOST }

    /**
     * @param holding     the glider is in one of the hands
     * @param airborne    in the air (not on the ground, not swimming, not riding, not creative-flying)
     * @param gliding     currently gliding (synced fall-flying flag)
     * @param headForward the way the head faces (room space; only its horizontal part is used)
     */
    public record Sample(boolean holding, boolean airborne, boolean gliding, Vec mainPos, Vec offPos, Vec head,
                         Vec headForward) {}

    public static final class Settings {
        public int airborneTicks = 3;              // in the air this long before arms can open the glider
        public double openSpread = 1.0;            // distance between the hands (arms spread wide)
        public double openReach = 0.35;            // each hand at least this far from the head (horizontally)
        public double openMaxDrop = 0.75;          // hands no lower than this below the head (arms out, not hanging)
        public int openTicks = 3;
        public int reopenDelay = 10;               // after an open/close: wait before the next open

        public double closeSpread = 0.55;          // hands closer than this -> close
        public int closeTicks = 4;

        public double boostSpeed = 2.0;            // m/s backwards, each hand
        public double boostAlignment = 0.6;        // cos between hand motion and backwards
        public int boostTicks = 2;
        public double boostTravel = 0.25;          // both hands travelled at least this far back
        public double rearmSpeed = 0.8;            // both hands slow below this before the next boost
    }

    private final Settings settings;
    private Vec prevMain, prevOff;
    private int airTicks, openHold, closeHold, sinceToggle = 1000;
    private boolean spreadSeen, wasGliding;
    private int boostFast;
    private double boostDist;
    private boolean boostArmed = true;

    public GliderGestureRecognizer() { this(new Settings()); }

    public GliderGestureRecognizer(Settings settings) { this.settings = settings; }

    public List<Event> tick(Sample s) {
        List<Event> out = new ArrayList<>(1);
        Vec vMain = prevMain == null ? Vec.ZERO : s.mainPos().sub(prevMain).scale(1 / TICK_SECONDS);
        Vec vOff = prevOff == null ? Vec.ZERO : s.offPos().sub(prevOff).scale(1 / TICK_SECONDS);
        prevMain = s.mainPos();
        prevOff = s.offPos();
        sinceToggle++;
        airTicks = s.airborne() ? airTicks + 1 : 0;
        if (s.gliding() != wasGliding) {
            spreadSeen = false;
            closeHold = 0;
            wasGliding = s.gliding();
        }
        double spread = s.mainPos().sub(s.offPos()).length();

        if (!s.holding()) {
            openHold = closeHold = boostFast = 0;
            return out;
        }
        if (!s.gliding()) {
            boolean pose = s.airborne() && airTicks >= settings.airborneTicks && armsOut(s, spread);
            openHold = pose ? openHold + 1 : 0;
            if (openHold >= settings.openTicks && sinceToggle > settings.reopenDelay) {
                openHold = 0;
                sinceToggle = 0;
                out.add(new Event(Type.OPEN));
            }
            boostFast = 0;
            return out;
        }

        // gliding
        openHold = 0;
        if (spread >= settings.openSpread * 0.9) spreadSeen = true;
        closeHold = spreadSeen && spread < settings.closeSpread ? closeHold + 1 : 0;
        if (closeHold >= settings.closeTicks) {
            closeHold = 0;
            spreadSeen = false;
            sinceToggle = 0;
            out.add(new Event(Type.CLOSE));
            return out;
        }

        Vec back = flat(s.headForward()).scale(-1);
        if (vMain.length() < settings.rearmSpeed && vOff.length() < settings.rearmSpeed) boostArmed = true;
        boolean pushing = boostArmed && pushesBack(vMain, back) && pushesBack(vOff, back);
        if (pushing) {
            boostFast++;
            boostDist += Math.min(vMain.dot(back), vOff.dot(back)) * TICK_SECONDS;
        } else {
            boostFast = 0;
            boostDist = 0;
        }
        if (boostFast >= settings.boostTicks && boostDist >= settings.boostTravel) {
            boostArmed = false;
            boostFast = 0;
            boostDist = 0;
            out.add(new Event(Type.BOOST));
        }
        return out;
    }

    private boolean armsOut(Sample s, double spread) {
        return spread >= settings.openSpread
                && flatLength(s.mainPos().sub(s.head())) >= settings.openReach
                && flatLength(s.offPos().sub(s.head())) >= settings.openReach
                && s.head().y() - s.mainPos().y() <= settings.openMaxDrop
                && s.head().y() - s.offPos().y() <= settings.openMaxDrop;
    }

    private boolean pushesBack(Vec v, Vec back) {
        double speed = v.length();
        return speed >= settings.boostSpeed && v.dot(back) / speed >= settings.boostAlignment;
    }

    public void reset() {
        prevMain = prevOff = null;
        airTicks = openHold = closeHold = boostFast = 0;
        boostDist = 0;
        spreadSeen = false;
        boostArmed = true;
    }

    public record Event(Type type) {}

    private static double flatLength(Vec v) { return Math.sqrt(v.x() * v.x() + v.z() * v.z()); }

    private static Vec flat(Vec v) {
        Vec f = new Vec(v.x(), 0, v.z()).normalized();
        return f.length() < 1e-6 ? new Vec(0, 0, -1) : f;
    }
}
