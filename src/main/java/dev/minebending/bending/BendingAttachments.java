package dev.minebending.bending;

import dev.minebending.Minebending;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.world.entity.player.Player;
import org.jspecify.annotations.Nullable;

/** Per-player bending data, saved with the player and synced to everyone (so other clients can show it later). */
public final class BendingAttachments {
    public static final AttachmentType<Element> ELEMENT = AttachmentRegistry.<Element>create(Minebending.id("element"), b -> b
            .persistent(Element.CODEC)
            .copyOnDeath()
            .syncWith(Element.STREAM_CODEC.cast(), AttachmentSyncPredicate.all()));

    private BendingAttachments() {}

    public static void init() {}

    public static @Nullable Element element(Player player) { return player.getAttached(ELEMENT); }

    public static boolean is(Player player, Element element) { return element(player) == element; }
}
