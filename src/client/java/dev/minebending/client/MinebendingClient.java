package dev.minebending.client;

import dev.minebending.Minebending;
import dev.minebending.client.render.BentBlockRenderer;
import dev.minebending.client.vr.VrBending;
import dev.minebending.registry.ModEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.loader.api.FabricLoader;

public class MinebendingClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModEntities.BENT_BLOCK, BentBlockRenderer::new);
        DesktopControls.init();

        boolean vivecraft = FabricLoader.getInstance().isModLoaded("vivecraft");
        if (vivecraft) VrBending.init();       // VrBending references Vivecraft classes: only touch it when present

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            DesktopControls.tick(mc);
            if (vivecraft) VrBending.tick(mc);
        });
        Minebending.LOGGER.info("Minebending client loaded (Vivecraft present: {})", vivecraft);
    }
}
