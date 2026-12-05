package dev.minebending.gesture;

/**
 * Something the player did with their hands that should become a bending move.
 *
 * @param type     what was recognized
 * @param hand     which hand did it (for WALL: the hand whose grip was pressed last; both are consumed)
 * @param velocity world-space hand velocity in m/s (for THROW: direction and speed of the throw), ZERO otherwise
 */
public record GestureEvent(Type type, Hand hand, Vec velocity) {
    public enum Type { LIFT, PILLAR, WALL, THROW, DROP }

    public enum Hand {
        MAIN, OFF;

        public Hand other() { return this == MAIN ? OFF : MAIN; }
    }
}
