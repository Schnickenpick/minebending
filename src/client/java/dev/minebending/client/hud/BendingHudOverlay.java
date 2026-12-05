package dev.minebending.client.hud;

import dev.minebending.Minebending;
import dev.minebending.bending.BendingAttachments;
import dev.minebending.bending.Element;
import dev.minebending.network.BendingHudPayload;
import dev.minebending.network.BendingHudPayload.Meter;
import dev.minebending.network.BendingHudPayload.MeterKind;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.TextColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The bending HUD: a small panel (default: left of the hotbar) with the moves still cooling down (item icons with a
 * sweep overlay, seconds left and a recharge strip in the element colour; both-hand moves show each hand as one half)
 * and the element's meters (heat, jet fuel, lightning charge, shield stamina, jumps, held orbs/blocks). Everything
 * only appears while it matters and fades out afterwards; with nothing to show the panel is gone.
 *
 * <p>Data comes from {@link BendingHudPayload}; cooldowns count down locally between packets. Vivecraft draws the
 * normal HUD on its own HUD panel, so this works in VR too.
 */
public final class BendingHudOverlay implements HudElement {
    private static final int SLOT = 18, SLOT_GAP = 2, STRIP = 3, PAD = 3;
    private static final int LABEL_W = 36, BAR_W = 48, ROW_H = 10;
    private static final int FLASH = 8;            // ticks a "ready" flash lingers on a finished cooldown
    private static final int LINGER = 10, FADE = 10;
    private static final int MIN_COOLDOWN = 10;    // shorter cooldowns (lift, draw) would only flicker

    private static final class Cd {
        double readyAt;
        int total;
    }

    private static final Map<String, Cd> COOLDOWNS = new LinkedHashMap<>();
    private static List<Meter> meters = List.of();
    private static final Map<MeterKind, Double> LAST_SHOWN = new EnumMap<>(MeterKind.class);
    private static long ticks;

    // ----------------------------------------------------------------------------------------------- state
    public static void init() {
        HudConfig.load();
        ClientPlayNetworking.registerGlobalReceiver(BendingHudPayload.TYPE, (payload, context) -> receive(payload));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, Minebending.id("bending_hud"), new BendingHudOverlay());
    }

    public static void tick(Minecraft mc) {
        if (mc.level != null && !mc.isPaused()) ticks++;
    }

    static void reset() {
        COOLDOWNS.clear();
        meters = List.of();
        LAST_SHOWN.clear();
    }

    static void receive(BendingHudPayload p) {
        Map<String, BendingHudPayload.Cooldown> incoming = new HashMap<>();
        for (BendingHudPayload.Cooldown c : p.cooldowns()) incoming.put(c.move(), c);
        // missing from the packet: finished (keep for the ready flash) or cleared, e.g. element changed (drop)
        COOLDOWNS.values().removeIf(cd -> cd.readyAt > ticks + 2);
        for (BendingHudPayload.Cooldown c : p.cooldowns()) {
            Cd cd = COOLDOWNS.computeIfAbsent(c.move(), k -> new Cd());
            cd.readyAt = ticks + c.remaining();
            cd.total = Math.max(1, c.total());
        }
        meters = p.meters();
    }

    // ---------------------------------------------------------------------------------------------- render
    private record Slot(String base, double mainFrac, double offFrac, boolean split, double remaining, double flash) {}

    private record Bar(Meter meter, float alpha) {}

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || HudConfig.anchor() == HudConfig.Anchor.HIDDEN) return;
        if (mc.gui.screen() != null && !(mc.gui.screen() instanceof ChatScreen)) return;
        Element element = BendingAttachments.element(mc.player);
        if (element == null) return;
        double now = ticks + delta.getGameTimeDeltaPartialTick(false);

        List<Slot> slots = slots(now);
        List<Bar> bars = bars(now);
        if (slots.isEmpty() && bars.isEmpty()) return;

        int rgb = elementRgb(element);
        Font font = mc.font;
        int slotsW = slots.isEmpty() ? 0 : slots.size() * (SLOT + SLOT_GAP) - SLOT_GAP;
        int w = Math.max(slotsW, bars.isEmpty() ? 0 : LABEL_W + BAR_W) + 2 * PAD;
        int h = bars.size() * ROW_H + (slots.isEmpty() ? 0 : SLOT + STRIP) + (bars.isEmpty() || slots.isEmpty() ? 0 : 2) + 2 * PAD;
        int sw = g.guiWidth(), sh = g.guiHeight();
        int x, y;
        HudConfig.Anchor anchor = HudConfig.anchor();
        int leftOfHotbar = sw / 2 - 91 - 29 - 4 - w;       // clear of the offhand slot
        int rightOfHotbar = sw / 2 + 91 + 29 + 4;
        if (anchor == HudConfig.Anchor.HOTBAR_LEFT && leftOfHotbar >= 2) {
            x = leftOfHotbar;
            y = sh - 2 - h;
        } else if (anchor == HudConfig.Anchor.HOTBAR_RIGHT && rightOfHotbar + w <= sw - 2) {
            x = rightOfHotbar;
            y = sh - 2 - h;
        } else {                                            // top left, or the screen is too narrow beside the hotbar
            x = 4;
            y = 4;
        }

        float panelAlpha = 0;
        for (Bar b : bars) panelAlpha = Math.max(panelAlpha, b.alpha);
        for (Slot s : slots) panelAlpha = Math.max(panelAlpha, s.remaining > 0 ? 1f : (float) s.flash);
        g.fill(x, y, x + w, y + h, argb(0.45f * panelAlpha, 0x000000));
        g.fill(x, y, x + w, y + 1, argb(0.7f * panelAlpha, rgb));    // thin element-coloured top edge

        int cy = y + PAD;
        for (Bar b : bars) {
            meterRow(g, font, b, x + PAD, cy, rgb, now);
            cy += ROW_H;
        }
        if (!bars.isEmpty() && !slots.isEmpty()) cy += 2;
        int cx = x + PAD;
        for (Slot s : slots) {
            slot(g, font, s, cx, cy, rgb, element);
            cx += SLOT + SLOT_GAP;
        }
    }

    private static List<Slot> slots(double now) {
        Map<String, double[]> grouped = new LinkedHashMap<>();       // base -> {main, off, split, remaining, flash}
        Iterator<Map.Entry<String, Cd>> it = COOLDOWNS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Cd> e = it.next();
            Cd cd = e.getValue();
            double remaining = cd.readyAt - now;
            if (remaining <= -FLASH) {
                it.remove();
                continue;
            }
            if (cd.total < MIN_COOLDOWN) continue;
            String key = e.getKey();
            String base = key;
            int hand = 0;                                            // 0 both, 1 main, 2 off
            if (key.endsWith("_main")) { base = key.substring(0, key.length() - 5); hand = 1; }
            else if (key.endsWith("_off")) { base = key.substring(0, key.length() - 4); hand = 2; }
            double frac = Math.max(0, Math.min(1, remaining / cd.total));
            double flash = remaining > 0 ? 0 : 1 + remaining / FLASH;
            double[] v = grouped.computeIfAbsent(base, k -> new double[]{0, 0, 0, 0, 0});
            if (hand != 2) v[0] = Math.max(v[0], frac);
            if (hand != 1) v[1] = Math.max(v[1], frac);
            if (hand != 0) v[2] = 1;
            v[3] = Math.max(v[3], remaining);
            v[4] = Math.max(v[4], flash);
        }
        List<Slot> out = new ArrayList<>();
        for (Map.Entry<String, double[]> e : grouped.entrySet()) {
            double[] v = e.getValue();
            out.add(new Slot(e.getKey(), v[0], v[1], v[2] > 0, v[3], v[4]));
        }
        out.sort((a, b) -> Integer.compare(order(a.base), order(b.base)));
        return out;
    }

    private static List<Bar> bars(double now) {
        List<Bar> out = new ArrayList<>();
        for (Meter m : meters) {
            if (shows(m)) LAST_SHOWN.put(m.kind(), now);
            Double last = LAST_SHOWN.get(m.kind());
            if (last == null) continue;
            double since = now - last;
            float alpha = since <= LINGER ? 1f : (float) Math.max(0, 1 - (since - LINGER) / FADE);
            if (alpha <= 0) continue;
            out.add(new Bar(m, alpha));
        }
        return out;
    }

    /** Is the meter away from its resting value (worth showing)? */
    static boolean shows(Meter m) {
        return switch (m.kind()) {
            case HEAT -> m.value() > 0 || m.active() || m.lockedTicks() > 0;
            case JET_FUEL -> m.value() < m.max() || m.active();
            case LIGHTNING -> m.active();
            case AIR_SHIELD, WATER_SHIELD -> m.value() < m.max() || m.active() || m.lockedTicks() > 0;
            case AIR_JUMPS -> m.value() < m.max();
            case WATER_ORBS, EARTH_BLOCKS -> m.value() > 0;
        };
    }

    private static void meterRow(GuiGraphicsExtractor g, Font font, Bar b, int x, int y, int rgb, double now) {
        Meter m = b.meter;
        float a = b.alpha;
        boolean blink = ((long) (now / 4)) % 2 == 0;
        float frac = m.max() <= 0 ? 0 : Math.max(0, Math.min(1, (float) m.value() / m.max()));
        String label;
        int color;
        switch (m.kind()) {
            case HEAT -> {
                label = m.lockedTicks() > 0 ? "Hot!" : "Heat";
                color = m.lockedTicks() > 0 ? (blink ? 0xFF3322 : 0x992211) : lerpRgb(0xFFB020, 0xFF2A10, frac);
            }
            case JET_FUEL -> {
                label = "Fuel";
                color = frac < 0.25f && blink ? 0xFF5522 : 0xFFCC40;
            }
            case LIGHTNING -> {
                boolean charged = m.value() >= m.max();
                label = charged ? "Ready" : "Charge";
                color = charged ? (blink ? 0xFFFFFF : 0x9AD8FF) : 0x7FC4FF;
            }
            case AIR_SHIELD, WATER_SHIELD -> {
                label = m.lockedTicks() > 0 ? (m.kind() == MeterKind.AIR_SHIELD ? "Winded" : "Resting") : "Shield";
                color = m.lockedTicks() > 0 ? 0x777777 : rgb;
            }
            case AIR_JUMPS -> { label = "Jumps"; color = rgb; }
            case WATER_ORBS -> { label = "Orbs"; color = rgb; }
            case EARTH_BLOCKS -> { label = "Blocks"; color = rgb; }
            default -> { label = m.kind().name(); color = rgb; }
        }
        boolean special = m.lockedTicks() > 0 || m.kind() == MeterKind.LIGHTNING;
        if (a > 0.1f) g.text(font, label, x, y + 1, argb(a, special ? color : rgb), true);
        int bx = x + LABEL_W, by = y + 2;
        boolean pips = m.kind() == MeterKind.AIR_JUMPS || m.kind() == MeterKind.WATER_ORBS || m.kind() == MeterKind.EARTH_BLOCKS;
        if (pips) {
            int n = Math.max(1, Math.min(8, m.max()));
            int pw = Math.min(10, (BAR_W - (n - 1) * 2) / n);
            for (int i = 0; i < n; i++) {
                int px = bx + i * (pw + 2);
                g.fill(px, by, px + pw, by + 5, argb(0.6f * a, 0x101010));
                if (i < m.value()) g.fill(px, by, px + pw, by + 5, argb(a, color));
            }
            return;
        }
        g.fill(bx - 1, by - 1, bx + BAR_W + 1, by + 6, argb(0.7f * a, 0x000000));
        g.fill(bx, by, bx + BAR_W, by + 5, argb(0.6f * a, 0x202020));
        int fw = Math.round(BAR_W * frac);
        if (fw > 0) {
            g.fill(bx, by, bx + fw, by + 5, argb(a, color));
            g.fill(bx, by, bx + fw, by + 1, argb(0.5f * a, 0xFFFFFF));       // highlight
        }
        if (m.kind() == MeterKind.HEAT) {                                      // overheat mark at the end of the bar
            g.fill(bx + BAR_W - 1, by - 1, bx + BAR_W, by + 6, argb(0.8f * a, 0xFF2A10));
        }
    }

    private static void slot(GuiGraphicsExtractor g, Font font, Slot s, int x, int y, int rgb, Element element) {
        boolean cooling = s.remaining > 0;
        float a = cooling ? 1f : (float) s.flash;
        g.fill(x, y, x + SLOT, y + SLOT, argb(0.55f * a, 0x000000));
        g.outline(x, y, SLOT, SLOT, argb(0.6f * a, cooling ? 0x000000 : 0xFFFFFF));
        if (a > 0.35f) g.item(icon(s.base, element), x + 1, y + 1);
        int dark = 0xA0101010;
        if (s.split) {                                // left half = off hand, right half = main hand
            sweep(g, x + 1, y + 1, 8, s.offFrac, dark);
            sweep(g, x + 9, y + 1, 8, s.mainFrac, dark);
        } else {
            sweep(g, x + 1, y + 1, 16, s.mainFrac, dark);
        }
        double frac = Math.max(s.mainFrac, s.offFrac);
        int sy = y + SLOT + 1;
        g.fill(x, sy, x + SLOT, sy + 2, argb(0.5f * a, 0x000000));
        g.fill(x, sy, x + (int) Math.round(SLOT * (1 - frac)), sy + 2, argb(a, cooling ? rgb : 0xFFFFFF));
        if (!cooling) {
            g.fill(x + 1, y + 1, x + SLOT - 1, y + SLOT - 1, argb(0.35f * a, 0xFFFFFF));    // ready flash
        } else if (s.remaining >= 20) {
            String secs = Integer.toString((int) Math.ceil(s.remaining / 20.0));
            g.text(font, secs, x + SLOT - font.width(secs), y + SLOT - 8, 0xFFFFFFFF, true);
        }
    }

    /** Darkens the still-cooling part (bottom up, like vanilla item cooldowns). */
    private static void sweep(GuiGraphicsExtractor g, int x, int y, int w, double frac, int color) {
        if (frac <= 0) return;
        int hgt = (int) Math.ceil(16 * frac);
        g.fill(x, y + 16 - hgt, x + w, y + 16, color);
    }

    // ------------------------------------------------------------------------------------------------ moves
    private static final List<String> ORDER = List.of(
            "fire_blast", "fire_nova", "fire_lightning",
            "air_blast", "air_jump", "air_tornado",
            "water_draw", "water_wave", "water_freeze",
            "earth_lift", "earth_pillar", "earth_wall");
    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    private static int order(String base) {
        int i = ORDER.indexOf(base);
        return i < 0 ? ORDER.size() : i;
    }

    private static ItemStack icon(String base, Element element) {
        return ICONS.computeIfAbsent(base, b -> new ItemStack(iconItem(b, element)));
    }

    private static Item iconItem(String base, Element element) {
        return switch (base) {
            case "fire_blast" -> Items.FIRE_CHARGE;
            case "fire_nova" -> Items.MAGMA_CREAM;
            case "fire_lightning" -> Items.LIGHTNING_ROD.asList().get(0);
            case "air_blast" -> Items.WIND_CHARGE;
            case "air_jump" -> Items.FEATHER;
            case "air_tornado" -> Items.BREEZE_ROD;
            case "water_draw" -> Items.WATER_BUCKET;
            case "water_wave" -> Items.NAUTILUS_SHELL;
            case "water_freeze" -> Items.BLUE_ICE;
            case "earth_lift" -> Items.COARSE_DIRT;
            case "earth_pillar" -> Items.POINTED_DRIPSTONE;
            case "earth_wall" -> Items.STONE_BRICKS;
            default -> base.startsWith("fire") ? Items.BLAZE_POWDER
                    : base.startsWith("air") ? Items.WIND_CHARGE
                    : base.startsWith("water") ? Items.PRISMARINE_SHARD
                    : base.startsWith("earth") ? Items.COBBLESTONE
                    : switch (element) {
                        case FIRE -> Items.BLAZE_POWDER;
                        case AIR -> Items.WIND_CHARGE;
                        case WATER -> Items.PRISMARINE_SHARD;
                        case EARTH -> Items.COBBLESTONE;
                    };
        };
    }

    // ------------------------------------------------------------------------------------------------- misc
    static int elementRgb(Element e) {
        TextColor c = TextColor.fromLegacyFormat(e.color());
        return c == null ? 0xFFFFFF : c.getValue() & 0xFFFFFF;
    }

    private static int argb(float alpha, int rgb) {
        int a = Math.round(Math.max(0, Math.min(1, alpha)) * 255);
        return (a << 24) | (rgb & 0xFFFFFF);
    }

    private static int lerpRgb(int from, int to, float t) {
        int r = (int) (((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * t);
        int gg = (int) (((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * t);
        int b = (int) ((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (r << 16) | (gg << 8) | b;
    }
}
