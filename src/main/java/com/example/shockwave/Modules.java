package com.example.shockwave;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import net.fabricmc.loader.api.FabricLoader;

/** Module list + on/off state, saved to config/shader_visuals.properties. */
public final class Modules {
    public record Module(String id, String name, String desc, boolean implemented) {}

    public static final List<Module> ALL = List.of(
            new Module("shockwave", "Shockwave", "Jump rings", true),
            new Module("halo", "Halo", "Angel halo", true),
            new Module("wings", "Wings", "Angel wings", true),
            new Module("chinahat", "China Hat", "Cone hat", true),
            new Module("shield", "Shield", "Energy bubble", true),
            new Module("constellation", "Constellation", "Linked stars", false),
            new Module("aurora", "Aurora", "Sky curtains", false),
            new Module("petals", "Petals", "Falling petals", true),
            new Module("lanterns", "Lanterns", "Sky lanterns", false),
            new Module("stardust", "Stardust", "Twinkling stars", true),
            new Module("grid", "Grid", "Ground grid", true),
            new Module("energy", "Energy", "Rising streaks", true),
            new Module("blockoverlay", "Block Overlay", "Block highlight", true),
            new Module("reticle", "Target Reticle", "Target marker", true),
            new Module("hitparticles", "Hit Particles", "Hit stars", true),
            new Module("killeffects", "Kill Effects", "Finishers on your kills", false),
            new Module("tint", "Screen Tint", "Colour wash", true));

    private static final Set<String> ON = new HashSet<>(
            Set.of("shockwave", "halo", "wings", "stardust", "tint"));

    private static final int DEFAULT_COLOR = 0x66E6FF;
    private static final Map<String, Integer> COLORS = new HashMap<>();

    private Modules() {}

    public static int color(String id) { return COLORS.getOrDefault(id, DEFAULT_COLOR); }

    public static void setColor(String id, int rgb) { COLORS.put(id, rgb & 0xFFFFFF); }

    public static void setAll(int rgb) {
        for (Module m : ALL) COLORS.put(m.id(), rgb & 0xFFFFFF);
        save();
    }

    public static boolean on(String id) { return ON.contains(id); }

    public static void toggle(String id) {
        if (!ON.remove(id)) ON.add(id);
        save();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("shader_visuals.properties");
    }

    public static void load() {
        try {
            if (!Files.exists(file())) return;
            Properties p = new Properties();
            try (Reader r = Files.newBufferedReader(file())) { p.load(r); }
            ON.clear();
            for (Module m : ALL) if (m.implemented() && "true".equals(p.getProperty("module." + m.id()))) ON.add(m.id());
            for (Module m : ALL) {
                String c = p.getProperty("color." + m.id());
                if (c != null) COLORS.put(m.id(), Integer.parseInt(c, 16) & 0xFFFFFF);
            }
        } catch (Exception ignored) {}
    }

    public static void save() {
        try {
            Properties p = new Properties();
            for (Module m : ALL) p.setProperty("module." + m.id(), String.valueOf(ON.contains(m.id())));
            for (Module m : ALL) p.setProperty("color." + m.id(), String.format("%06X", color(m.id())));
            try (Writer w = Files.newBufferedWriter(file())) { p.store(w, "Shader Visuals"); }
        } catch (Exception ignored) {}
    }
}
