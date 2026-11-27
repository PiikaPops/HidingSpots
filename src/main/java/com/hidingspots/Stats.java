package com.hidingspots;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.TreeMap;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

/** Compteurs de trouvailles : session en cours (remise à zéro à chaque connexion) et total (sauvegardé). */
final class Stats {
    static final class Counters {
        int found;
        int shiny;
        TreeMap<String, Integer> foundByFamily = new TreeMap<>();
        TreeMap<String, Integer> shinyByFamily = new TreeMap<>();
        int pokemon;
        int items;
        int empty;
        int unknown;
        TreeMap<String, Integer> itemsGot = new TreeMap<>();
        TreeMap<String, Integer> pokemonGot = new TreeMap<>();
        TreeMap<String, Integer> shinyPokemonGot = new TreeMap<>();
        int paintings;
        long huntMs;
        String lastShiny;
        int foundSinceLastShiny;
    }

    private static final class Saved {
        boolean hud = true;
        Counters total = new Counters();
    }

    private static final Path FILE = FabricLoader.getInstance().getGameDir().resolve("hidingspots")
            .resolve("stats.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    static Counters session = new Counters();
    static Counters total;
    static boolean hud;
    private static boolean dirty;
    private static long lastSaveMs;

    static {
        Saved saved = null;
        try {
            if (Files.exists(FILE)) {
                try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
                    saved = GSON.fromJson(reader, Saved.class);
                }
            }
        } catch (IOException | RuntimeException e) {
            HidingSpotsClient.LOG.error("stats.json illisible, compteurs repartis de zéro", e);
        }
        if (saved == null) {
            saved = new Saved();
        }
        total = saved.total == null ? new Counters() : saved.total;
        hud = saved.hud;
    }

    private Stats() {
    }

    /** Applique une modification aux deux jeux de compteurs. */
    static void both(java.util.function.Consumer<Counters> change) {
        change.accept(session);
        change.accept(total);
        dirty = true;
    }

    static void add(TreeMap<String, Integer> map, String key, int amount) {
        map.merge(key, amount, Integer::sum);
    }

    static void resetSession() {
        session = new Counters();
    }

    static void resetTotal() {
        total = new Counters();
        dirty = true;
        save();
    }

    static void setHud(boolean value) {
        hud = value;
        dirty = true;
        save();
    }

    /** Sauvegarde au plus toutes les 30 s, ou immédiatement si {@code force}. */
    static void maybeSave(boolean force) {
        long now = System.currentTimeMillis();
        if (dirty && (force || now - lastSaveMs > 30_000)) {
            save();
        }
    }

    private static void save() {
        lastSaveMs = System.currentTimeMillis();
        try {
            Files.createDirectories(FILE.getParent());
            Saved saved = new Saved();
            saved.hud = hud;
            saved.total = total;
            Path tmp = FILE.resolveSibling("stats.json.tmp");
            try (Writer writer = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                GSON.toJson(saved, writer);
            }
            Files.move(tmp, FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            dirty = false;
        } catch (IOException | RuntimeException e) {
            HidingSpotsClient.LOG.error("Sauvegarde de stats.json impossible", e);
        }
    }
}
