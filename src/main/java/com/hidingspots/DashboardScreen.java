package com.hidingspots;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import com.hidingspots.Stats.Counters;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;

/** Tableau de bord des trouvailles : session en cours et total, défilable à la molette. */
final class DashboardScreen extends Screen {
    private record Row(String label, String session, String total, int color, boolean header) {
    }

    private static final int GOLD = 0xFFD86E;
    private static final int PINK = 0xFF8AE0;
    private static final int TEXT = 0xE6E6E6;
    private static final int MUTED = 0x9A9A9A;
    private static final int LINE = 11;
    private static final int TOP = 34;

    private double scroll;

    DashboardScreen() {
        super(Text.literal("Cachettes — tableau de bord"));
    }

    @Override
    protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("Fermer"), b -> close())
                .dimensions(width / 2 - 50, height - 26, 100, 20).build());
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontal, double vertical) {
        scroll = Math.max(0, scroll - vertical * LINE * 3);
        return true;
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        ctx.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, GOLD);

        List<Row> rows = rows();
        int panelWidth = Math.min(420, width - 32);
        int x0 = (width - panelWidth) / 2;
        int colSession = x0 + panelWidth - 150;
        int colTotal = x0 + panelWidth - 60;
        int bottom = height - 34;

        ctx.drawTextWithShadow(textRenderer, Text.literal("Session"), colSession, TOP - 12, MUTED);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Total"), colTotal, TOP - 12, MUTED);
        ctx.fill(x0 - 6, TOP - 2, x0 + panelWidth + 6, bottom, 0x88000000);

        int contentHeight = rows.size() * LINE;
        scroll = Math.min(scroll, Math.max(0, contentHeight - (bottom - TOP - 4)));
        ctx.enableScissor(x0 - 6, TOP, x0 + panelWidth + 6, bottom);
        int y = TOP + 2 - (int) scroll;
        for (Row row : rows) {
            if (y > TOP - LINE && y < bottom) {
                if (row.header()) {
                    ctx.drawTextWithShadow(textRenderer, Text.literal(row.label()), x0, y + 2, GOLD);
                } else {
                    ctx.drawTextWithShadow(textRenderer, Text.literal(row.label()), x0 + 6, y, row.color());
                    ctx.drawTextWithShadow(textRenderer, Text.literal(row.session()), colSession, y, TEXT);
                    ctx.drawTextWithShadow(textRenderer, Text.literal(row.total()), colTotal, y, TEXT);
                }
            }
            y += row.header() ? LINE + 4 : LINE;
        }
        ctx.disableScissor();
    }

    // ------------------------------------------------------------------ contenu

    private static List<Row> rows() {
        Counters s = Stats.session;
        Counters t = Stats.total;
        List<Row> rows = new ArrayList<>();

        header(rows, "Trouvailles");
        row(rows, "Cachettes trouvées", s.found, t.found, TEXT);
        row(rows, "✦ Cachettes chromatiques", s.shiny, t.shiny, PINK);
        rows.add(new Row("Taux chromatique", ratio(s.found, s.shiny), ratio(t.found, t.shiny), MUTED, false));
        rows.add(new Row("Depuis la dernière chromatique", Integer.toString(s.foundSinceLastShiny),
                Integer.toString(t.foundSinceLastShiny), MUTED, false));
        rows.add(new Row("Temps de jeu", duration(s.huntMs), duration(t.huntMs), MUTED, false));
        rows.add(new Row("Cachettes / heure", perHour(s.found, s.huntMs), perHour(t.found, t.huntMs), MUTED, false));
        if (t.lastShiny != null) {
            rows.add(new Row("Dernière : " + t.lastShiny, "", "", PINK, false));
        }

        header(rows, "Par famille (chromatiques entre parenthèses)");
        TreeSet<String> families = new TreeSet<>(t.foundByFamily.keySet());
        families.addAll(s.foundByFamily.keySet());
        if (families.isEmpty()) {
            rows.add(new Row("Aucune pour l'instant", "", "", MUTED, false));
        }
        for (String f : families) {
            rows.add(new Row(Families.label(f), withShiny(s.foundByFamily, s.shinyByFamily, f),
                    withShiny(t.foundByFamily, t.shinyByFamily, f), Families.color(f), false));
        }

        header(rows, "Contenu des cachettes");
        row(rows, "Pokémon", s.pokemon, t.pokemon, TEXT);
        row(rows, "Objet", s.items, t.items, TEXT);
        row(rows, "Vide", s.empty, t.empty, TEXT);
        if (s.unknown + t.unknown > 0) {
            row(rows, "Inconnu", s.unknown, t.unknown, MUTED);
        }
        row(rows, "Tableaux", s.paintings, t.paintings, GOLD);

        header(rows, "Objets obtenus");
        top(rows, s.itemsGot, t.itemsGot, null, 25);

        header(rows, "Pokémon sortis");
        top(rows, s.pokemonGot, t.pokemonGot, t.shinyPokemonGot, 25);
        return rows;
    }

    private static void header(List<Row> rows, String label) {
        rows.add(new Row(label, "", "", GOLD, true));
    }

    private static void row(List<Row> rows, String label, int session, int total, int color) {
        rows.add(new Row(label, Integer.toString(session), Integer.toString(total), color, false));
    }

    private static void top(List<Row> rows, Map<String, Integer> session, Map<String, Integer> total,
            Map<String, Integer> shinyTotal, int limit) {
        if (total.isEmpty()) {
            rows.add(new Row("Rien pour l'instant", "", "", MUTED, false));
            return;
        }
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(new TreeMap<>(total).entrySet());
        sorted.sort(Comparator.comparing(Map.Entry<String, Integer>::getValue).reversed());
        for (int i = 0; i < Math.min(limit, sorted.size()); i++) {
            String key = sorted.get(i).getKey();
            int shiny = shinyTotal == null ? 0 : shinyTotal.getOrDefault(key, 0);
            rows.add(new Row(key + (shiny > 0 ? " §d(✦" + shiny + ")" : ""),
                    Integer.toString(session.getOrDefault(key, 0)), Integer.toString(sorted.get(i).getValue()),
                    TEXT, false));
        }
        if (sorted.size() > limit) {
            rows.add(new Row("… et " + (sorted.size() - limit) + " autres", "", "", MUTED, false));
        }
    }

    private static String withShiny(Map<String, Integer> found, Map<String, Integer> shiny, String family) {
        int n = found.getOrDefault(family, 0);
        int sh = shiny.getOrDefault(family, 0);
        return sh > 0 ? n + " (" + sh + ")" : Integer.toString(n);
    }

    private static String ratio(int found, int shiny) {
        if (shiny == 0) {
            return "—";
        }
        return String.format(Locale.ROOT, "1/%.0f", (double) found / shiny);
    }

    private static String perHour(int found, long ms) {
        if (ms < 60_000) {
            return "—";
        }
        return String.format(Locale.ROOT, "%.1f", found / (ms / 3_600_000.0));
    }

    private static String duration(long ms) {
        long minutes = ms / 60_000;
        return minutes >= 60 ? (minutes / 60) + " h " + String.format(Locale.ROOT, "%02d", minutes % 60)
                : minutes + " min";
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
