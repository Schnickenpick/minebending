package dev.minebending.gesture;

/** Minimal immutable 3D vector so the gesture code has no Minecraft dependency (unit-testable). */
public record Vec(double x, double y, double z) {
    public static final Vec ZERO = new Vec(0, 0, 0);

    public Vec add(Vec o) { return new Vec(x + o.x, y + o.y, z + o.z); }
    public Vec sub(Vec o) { return new Vec(x - o.x, y - o.y, z - o.z); }
    public Vec scale(double s) { return new Vec(x * s, y * s, z * s); }
    public double dot(Vec o) { return x * o.x + y * o.y + z * o.z; }
    public double length() { return Math.sqrt(x * x + y * y + z * z); }

    public Vec normalized() {
        double l = length();
        return l < 1e-9 ? ZERO : scale(1.0 / l);
    }
}
