package dev.minebending.client;

import dev.minebending.Minebending;
import dev.minebending.client.render.BentBlockRenderer;
import dev.minebending.client.vr.VrBending;
import dev.minebending.registry.ModEntities;
import dev.minebending.client.fx.AirFx;
import dev.minebending.client.fx.FireFx;
import dev.minebending.client.fx.WaterFx;
import dev.minebending.client.render.WaterOrbRenderer;
import dev.minebending.network.FxPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.renderer.entity.ThrownItemRenderer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.fabricmc.loader.api.FabricLoader;

public class MinebendingClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(ModEntities.BENT_BLOCK, BentBlockRenderer::new);
        // fire blast core: a full-bright, oversized fire charge sprite (the flame trail comes from particles)
        EntityRendererRegistry.register(ModEntities.FIREBALL, ctx -> new ThrownItemRenderer<>(ctx, 1.6f, true));
        EntityRendererRegistry.register(ModEntities.WATER_ORB, WaterOrbRenderer::new);
        EntityRendererRegistry.register(ModEntities.LIGHTNING_ARC, dev.minebending.client.render.LightningArcRenderer::new);
        dev.minebending.client.render.LightningChargeRenderer.register();     // arcs at the fingers while charging
        ClientPlayNetworking.registerGlobalReceiver(FxPayload.TYPE, (payload, context) -> {
            FireFx.play(payload);      // each element's FX class ignores the kinds that aren't its own
            AirFx.play(payload);
            WaterFx.play(payload);
        });
        DesktopControls.init();
        dev.minebending.client.hud.BendingHudOverlay.init();

        boolean vivecraft = FabricLoader.getInstance().isModLoaded("vivecraft");
        if (vivecraft) VrBending.init();       // VrBending references Vivecraft classes: only touch it when present

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            DesktopControls.tick(mc);
            dev.minebending.client.hud.BendingHudOverlay.tick(mc);
            ClientGlider.tick(mc);
            FireFx.tick(mc);
            AirFx.tick(mc);
            WaterFx.tick(mc);
            if (vivecraft) VrBending.tick(mc);
        });
        Minebending.LOGGER.info("Minebending client loaded (Vivecraft present: {})", vivecraft);
    }
}
