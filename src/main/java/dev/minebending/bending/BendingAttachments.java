package dev.minebending.bending;

import dev.minebending.Minebending;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** Per-player bending data, saved with the player and synced to everyone (so other clients can show it later). */
public final class BendingAttachments {
    public static final AttachmentType<Element> ELEMENT = AttachmentRegistry.<Element>create(Minebending.id("element"), b -> b
            .persistent(Element.CODEC)
            .copyOnDeath()
            .syncWith(Element.STREAM_CODEC.cast(), AttachmentSyncPredicate.all()));

    /** Live firebending state (flame stream / jets, see FireBending bits): not saved, synced so others see the fire. */
    public static final AttachmentType<Byte> FIRE_STATE = AttachmentRegistry.<Byte>create(Minebending.id("fire_state"), b -> b
            .syncWith(ByteBufCodecs.BYTE.cast(), AttachmentSyncPredicate.all()));

    /** Live airbending state (shield, see AirBending bits): not saved, synced so others see the wind. */
    public static final AttachmentType<Byte> AIR_STATE = AttachmentRegistry.<Byte>create(Minebending.id("air_state"), b -> b
            .syncWith(ByteBufCodecs.BYTE.cast(), AttachmentSyncPredicate.all()));

    /** Live waterbending state (shield, see WaterBending bits): not saved, synced so others see the water. */
    public static final AttachmentType<Byte> WATER_STATE = AttachmentRegistry.<Byte>create(Minebending.id("water_state"), b -> b
            .syncWith(ByteBufCodecs.BYTE.cast(), AttachmentSyncPredicate.all()));

    private BendingAttachments() {}

    public static byte airState(Player player) {
        Byte b = player.getAttached(AIR_STATE);
        return b == null ? 0 : b;
    }

    public static byte waterState(Player player) {
        Byte b = player.getAttached(WATER_STATE);
        return b == null ? 0 : b;
    }

    public static byte fireState(Player player) {
        Byte b = player.getAttached(FIRE_STATE);
        return b == null ? 0 : b;
    }

    public static void init() {}

    public static @Nullable Element element(Player player) { return player.getAttached(ELEMENT); }

    public static boolean is(Player player, Element element) { return element(player) == element; }
}
