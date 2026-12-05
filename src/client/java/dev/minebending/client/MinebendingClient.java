package dev.minebending.client;

import dev.minebending.Minebending;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

public class MinebendingClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        boolean vivecraft = FabricLoader.getInstance().isModLoaded("vivecraft");
        Minebending.LOGGER.info("Minebending client loaded (Vivecraft present: {})", vivecraft);
    }
}
