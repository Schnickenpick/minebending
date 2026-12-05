package dev.minebending.client.hud;

import dev.minebending.Minebending;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Where the bending HUD sits. Stored in {@code config/minebending-hud.properties} ({@code anchor=hotbar_left},
 * {@code hotbar_right}, {@code top_left} or {@code hidden}); the element screen (K) has a button that cycles it, so
 * VR players never have to edit a file.
 */
public final class HudConfig {
    public enum Anchor {
        HOTBAR_LEFT("left of hotbar"), HOTBAR_RIGHT("right of hotbar"), TOP_LEFT("top left"), HIDDEN("hidden");

        public final String label;

        Anchor(String label) { this.label = label; }
    }

    private static Anchor anchor = Anchor.HOTBAR_LEFT;

    private HudConfig() {}

    public static Anchor anchor() { return anchor; }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("minebending-hud.properties"); }

    public static void load() {
        Path f = file();
        if (!Files.isRegularFile(f)) return;
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(f)) {
            p.load(r);
            anchor = Anchor.valueOf(p.getProperty("anchor", "hotbar_left").trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IOException | IllegalArgumentException e) {
            Minebending.LOGGER.warn("Could not read {}: {}", f, e.toString());
        }
    }

    /** Next position (hotbar left -> hotbar right -> top left -> hidden -> ...), saved right away. */
    public static Anchor cycle() {
        anchor = Anchor.values()[(anchor.ordinal() + 1) % Anchor.values().length];
        Properties p = new Properties();
        p.setProperty("anchor", anchor.name().toLowerCase(java.util.Locale.ROOT));
        try {
            Files.createDirectories(file().getParent());
            try (Writer w = Files.newBufferedWriter(file())) {
                p.store(w, "Minebending HUD position: hotbar_left, hotbar_right, top_left or hidden");
            }
        } catch (IOException e) {
            Minebending.LOGGER.warn("Could not save HUD config: {}", e.toString());
        }
        return anchor;
    }
}
