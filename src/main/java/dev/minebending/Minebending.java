package dev.minebending;

import dev.minebending.air.AirBending;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.BendingCommands;
import dev.minebending.bending.Cooldowns;
import dev.minebending.earth.TerrainRaiser;
import dev.minebending.fire.FireBending;
import dev.minebending.water.TempBlocks;
import dev.minebending.water.WaterBending;
import dev.minebending.network.ServerNetworking;
import dev.minebending.registry.ModEntities;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Minebending implements ModInitializer {
    public static final String MOD_ID = "minebending";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath(MOD_ID, path); }

    @Override
    public void onInitialize() {
        ModEntities.init();
        dev.minebending.registry.ModItems.init();
        dev.minebending.air.Glider.init();
        BendingAttachments.init();
        ServerNetworking.init();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> BendingCommands.register(dispatcher));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            TerrainRaiser.tick();
            FireBending.tick(server);
            AirBending.tick(server);
            WaterBending.tick(server);
            TempBlocks.tick();
        });
        // temporary waterbending ice: revert before the world is saved; breaking it restores the original, no drops
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> TempBlocks.revertAll());
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, blockEntity) ->
                !(level instanceof ServerLevel sl && TempBlocks.isTemp(sl, pos) && TempBlocks.revertNow(sl, pos, true)));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            TerrainRaiser.clear();
            Cooldowns.clearAll();
            FireBending.clearAll();
            AirBending.clearAll();
            WaterBending.clearAll();
            TempBlocks.clear();
        });
        LOGGER.info("Minebending loaded");
    }
}
