package dev.minebending.gesture;

/**
 * Keyboard/mouse lightning: while the lightning key is held, swirl the mouse in circles to gather energy. Fed the
 * camera rotation change every tick (degrees). Same rules as VR: steady circling charges, stopping or jerking breaks
 * it. Pure logic, unit-tested.
 */
public final class SwirlTracker {
    public enum Result { GATHERING, CHARGED, BROKEN }

    public double minSpeed = 3;        // degrees/tick
    public double maxSpeed = 45;
    public int chargeTicks = 30;
    public double minTurn = 3 * Math.PI;   // 1.5 circles of mouse movement
    public int stallTicks = 12;

    private double prevX = Double.NaN, prevY;
    private int flow, stall;
    private double turn;
    private boolean charged, broken;

    public Result tick(double dYaw, double dPitch) {
        if (broken) return Result.BROKEN;
        if (charged) return Result.CHARGED;
        double speed = Math.hypot(dYaw, dPitch);
        if (speed > maxSpeed) return broken();
        if (speed >= minSpeed) {
            flow++;
            stall = 0;
            if (!Double.isNaN(prevX)) {
                double dot = (prevX * dYaw + prevY * dPitch) / (Math.hypot(prevX, prevY) * speed);
                double angle = Math.acos(Math.max(-1, Math.min(1, dot)));
                if (angle <= 0.8) turn += angle;              // smooth turning only; reversals don't count
            }
            prevX = dYaw;
            prevY = dPitch;
        } else if (++stall > stallTicks) {
            return broken();
        }
        if (flow >= chargeTicks && turn >= minTurn) charged = true;
        return charged ? Result.CHARGED : Result.GATHERING;
    }

    private Result broken() {
        broken = true;
        return Result.BROKEN;
    }

    public double progress() {
        if (charged) return 1;
        return Math.min(1, Math.min((double) flow / chargeTicks, turn / minTurn));
    }

    public void reset() {
        prevX = Double.NaN;
        flow = stall = 0;
        turn = 0;
        charged = broken = false;
    }
}
