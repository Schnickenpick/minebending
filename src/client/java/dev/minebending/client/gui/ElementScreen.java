package dev.minebending.client.gui;

import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.network.ChooseElementPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Pick your element. Opens on first join (when you have none) and with the "Choose element" key (K). Works in VR
 * too: Vivecraft lets you click it with the controller laser.
 */
public class ElementScreen extends Screen {
    private static final int BUTTON_W = 150, BUTTON_H = 20, GAP = 8;

    public ElementScreen() { super(Component.literal("Choose your element")); }

    @Override
    protected void init() {
        int cx = width / 2, top = height / 2 - 40;
        Element[] order = {Element.EARTH, Element.FIRE, Element.AIR, Element.WATER};
        for (int i = 0; i < order.length; i++) {
            Element e = order[i];
            int x = cx + (i % 2 == 0 ? -BUTTON_W - GAP / 2 : GAP / 2);
            int y = top + (i / 2) * (BUTTON_H + GAP);
            Component label = Component.literal(name(e) + "bending").withStyle(e.color());
            addRenderableWidget(Button.builder(label, b -> choose(e))
                    .bounds(x, y, BUTTON_W, BUTTON_H)
                    .tooltip(Tooltip.create(Component.literal(description(e))))
                    .build());
        }
        addRenderableWidget(Button.builder(Component.literal("Decide later"), b -> onClose())
                .bounds(cx - 60, top + 2 * (BUTTON_H + GAP) + 12, 120, BUTTON_H)
                .build());
        addRenderableWidget(Button.builder(hudLabel(), b -> {
                    dev.minebending.client.hud.HudConfig.cycle();
                    b.setMessage(hudLabel());
                })
                .bounds(cx - 75, top + 3 * (BUTTON_H + GAP) + 12, 150, BUTTON_H)
                .tooltip(Tooltip.create(Component.literal("Where the bending HUD (cooldowns, heat, fuel, shield...) sits. In VR it is on Vivecraft's HUD panel.")))
                .build());
    }

    private static Component hudLabel() {
        return Component.literal("HUD: " + dev.minebending.client.hud.HudConfig.anchor().label);
    }

    private void choose(Element e) {
        if (ClientPlayNetworking.canSend(ChooseElementPayload.TYPE)) ClientPlayNetworking.send(new ChooseElementPayload(e));
        onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        int top = height / 2 - 40;
        g.centeredText(font, "Choose your element", width / 2, top - 34, 0xFFFFFFFF);
        Minecraft mc = Minecraft.getInstance();
        Element current = mc.player == null ? null : BendingAttachments.element(mc.player);
        String sub = current == null ? "Hover a button to see its moves. You can change later with K."
                : "Current: " + name(current) + "bending. Hover a button to see its moves.";
        g.centeredText(font, sub, width / 2, top - 20, 0xFFAAAAAA);
        g.centeredText(font, "Cooldowns and meters appear in a small HUD. /bending info lists your moves.",
                width / 2, top + 4 * (BUTTON_H + GAP) + 14, 0xFF888888);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    private static String name(Element e) {
        String id = e.getSerializedName();
        return Character.toUpperCase(id.charAt(0)) + id.substring(1);
    }

    private static String description(Element e) {
        return switch (e) {
            case EARTH -> "Rip blocks from the ground and throw them, raise pillars and walls.";
            case FIRE -> "Fire blasts, flamethrower, fire jets, fire nova - and lightning, if you can master it.";
            case AIR -> "Gusts that blow everything away, air shield, air jumps, tornadoes.";
            case WATER -> "Draw and throw water, water shield, freeze water and mobs, waves.";
        };
    }
}
