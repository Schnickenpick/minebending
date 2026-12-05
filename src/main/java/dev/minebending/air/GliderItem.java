package dev.minebending.air;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/**
 * Aang's glider staff. Hold it in either hand and jump in mid-air (like an elytra) or press use while falling to
 * glide; press use again to fold it. The gliding itself is vanilla elytra flight, granted by {@link Glider}.
 */
public class GliderItem extends Item {
    public GliderItem(Properties properties) { super(properties); }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // runs on both sides (client first, then the server), so both agree on the gliding flag right away
        if (player.isFallFlying()) {
            player.stopFallFlying();
            return InteractionResult.SUCCESS;
        }
        if (!player.onGround() && player.tryToStartFallFlying()) return InteractionResult.SUCCESS;
        return InteractionResult.PASS;
    }
}
