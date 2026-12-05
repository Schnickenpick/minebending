package dev.minebending;

import dev.minebending.air.AirBending;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.BendingCommands;
import dev.minebending.bending.Cooldowns;
import dev.minebending.earth.TerrainRaiser;
import dev.minebending.fire.FireBending;
import dev.minebending.network.ServerNetworking;
import dev.minebending.registry.ModEntities;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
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
        BendingAttachments.init();
        ServerNetworking.init();
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> BendingCommands.register(dispatcher));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            TerrainRaiser.tick();
            FireBending.tick(server);
            AirBending.tick(server);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            TerrainRaiser.clear();
            Cooldowns.clearAll();
            FireBending.clearAll();
            AirBending.clearAll();
        });
        LOGGER.info("Minebending loaded");
    }
}
