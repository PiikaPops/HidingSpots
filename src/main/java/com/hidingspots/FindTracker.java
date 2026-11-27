package com.hidingspots;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import com.hidingspots.SpotSource.Spot;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.resource.language.I18n;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.text.TranslatableTextContent;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;

/**
 * Détecte les cachettes trouvées par le joueur et ce qu'elles donnent. Purement passif.
 *
 * Une cachette compte comme trouvée quand elle disparaît près du joueur ET qu'un signal d'ouverture arrive
 * (son Pokémon / objet, ou message « il n'y avait rien ici »), ou quand elle disparaît alors que le joueur
 * était dessus. Une cachette qui expire simplement à côté de soi n'est pas comptée.
 */
final class FindTracker {
    static final FindTracker INSTANCE = new FindTracker();

    private static final String EMPTY_KEY = "chat.tropimon.rustling_spot.empty";
    private static final double NEAR = 12.0;
    private static final double ON_SPOT = 2.5;
    private static final long MATCH_WINDOW_MS = 4000;
    private static final long ITEM_WINDOW_MS = 10_000;
    private static final double POKEMON_RADIUS = 12.0;

    private record Removed(Spot spot, long timeMs, double dist) {
    }

    private record Outcome(String type, long timeMs) {
    }

    private record PendingPokemon(Vec3d pos, long timeMs) {
    }

    private final Map<Integer, Spot> known = new HashMap<>();
    private final Deque<Removed> removed = new ArrayDeque<>();
    private final Deque<Outcome> outcomes = new ArrayDeque<>();
    private final List<PendingPokemon> pokemonPending = new ArrayList<>();
    private final Map<Integer, Long> pokemonSeen = new HashMap<>();
    private Map<String, Integer> inventory;
    private String dimension;
    private long lastFoundMs;
    private long lastTickMs;
    private boolean inWorld;
    private Vec3d playerPos = Vec3d.ZERO;
    private int ticks;

    private FindTracker() {
    }

    void tick(MinecraftClient client) {
        ClientWorld world = client.world;
        ClientPlayerEntity player = client.player;
        long now = System.currentTimeMillis();
        if (world == null || player == null) {
            if (inWorld) { // déconnexion
                inWorld = false;
                clear();
                Stats.maybeSave(true);
            }
            return;
        }
        if (!inWorld) { // nouvelle connexion : nouvelle session
            inWorld = true;
            Stats.resetSession();
            clear();
            lastTickMs = now;
        }
        long elapsed = Math.min(now - lastTickMs, 1000);
        lastTickMs = now;
        Stats.both(c -> c.huntMs += elapsed);
        ticks++;

        playerPos = player.getPos();
        String dim = world.getRegistryKey().getValue().toString();
        if (!dim.equals(dimension)) {
            dimension = dim;
            clear();
        }

        Map<Integer, Spot> current = SpotSource.read();
        if (current != null) {
            for (Iterator<Map.Entry<Integer, Spot>> it = known.entrySet().iterator(); it.hasNext();) {
                Map.Entry<Integer, Spot> e = it.next();
                if (!current.containsKey(e.getKey())) {
                    double d = distance(e.getValue());
                    if (d <= NEAR) {
                        removed.addLast(new Removed(e.getValue(), now, d));
                    }
                    it.remove();
                }
            }
            for (Spot s : current.values()) {
                known.putIfAbsent(s.id(), s);
            }
        }

        matchFinds(now);
        tickInventory(client, player, now);
        tickPokemon(world, now);
        Stats.maybeSave(false);
    }

    // ------------------------------------------------------------------ signaux d'ouverture

    void onSound(Identifier id) {
        if (!inWorld || id == null) {
            return;
        }
        String path = id.getPath();
        if (path.contains("rustling_spot_pokemon")) {
            outcomes.addLast(new Outcome("POKEMON", System.currentTimeMillis()));
        } else if (path.contains("rustling_spot_item")) {
            outcomes.addLast(new Outcome("ITEM", System.currentTimeMillis()));
        }
    }

    void onMessage(Text message) {
        if (!inWorld || message == null) {
            return;
        }
        boolean empty = message.getContent() instanceof TranslatableTextContent t && EMPTY_KEY.equals(t.getKey());
        if (!empty && I18n.hasTranslation(EMPTY_KEY)) {
            empty = message.getString().equals(I18n.translate(EMPTY_KEY));
        }
        if (empty) {
            outcomes.addLast(new Outcome("EMPTY", System.currentTimeMillis()));
        }
    }

    // ------------------------------------------------------------------ appariement

    private void matchFinds(long now) {
        // Chaque signal est rattaché à la cachette disparue la plus proche dans la fenêtre de temps
        for (Iterator<Outcome> it = outcomes.iterator(); it.hasNext();) {
            Outcome o = it.next();
            Removed best = null;
            for (Removed r : removed) {
                if (Math.abs(r.timeMs() - o.timeMs()) <= MATCH_WINDOW_MS && (best == null || r.dist() < best.dist())) {
                    best = r;
                }
            }
            if (best != null) {
                removed.remove(best);
                it.remove();
                found(best.spot(), o.type(), now);
            } else if (now - o.timeMs() > MATCH_WINDOW_MS) {
                it.remove(); // signal sans cachette identifiable
            }
        }
        // Disparue sous les pieds sans signal : trouvée quand même (contenu inconnu) ; sinon simple expiration
        for (Iterator<Removed> it = removed.iterator(); it.hasNext();) {
            Removed r = it.next();
            if (now - r.timeMs() > MATCH_WINDOW_MS) {
                it.remove();
                if (r.dist() <= ON_SPOT) {
                    found(r.spot(), "UNKNOWN", now);
                }
            }
        }
    }

    private void found(Spot spot, String outcome, long now) {
        lastFoundMs = now;
        String family = spot.family();
        boolean shiny = spot.shiny();
        String when = LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd/MM HH:mm"));
        Stats.both(c -> {
            c.found++;
            Stats.add(c.foundByFamily, family, 1);
            if (shiny) {
                c.shiny++;
                Stats.add(c.shinyByFamily, family, 1);
                c.lastShiny = Families.label(family) + " — " + spot.pos().toShortString() + " — " + when;
                c.foundSinceLastShiny = 0;
            } else {
                c.foundSinceLastShiny++;
            }
            switch (outcome) {
                case "POKEMON" -> c.pokemon++;
                case "ITEM" -> c.items++;
                case "EMPTY" -> c.empty++;
                default -> c.unknown++;
            }
        });
        if (outcome.equals("POKEMON")) {
            pokemonPending.add(new PendingPokemon(spot.pos().toCenterPos(), now));
        }
    }

    // ------------------------------------------------------------------ objets obtenus

    private void tickInventory(MinecraftClient client, ClientPlayerEntity player, long now) {
        if (client.currentScreen != null) {
            inventory = null; // pas de comptage pendant les manipulations d'inventaire
            return;
        }
        Map<String, Integer> snapshot = new HashMap<>();
        Map<String, Boolean> painting = new HashMap<>();
        PlayerInventory inv = player.getInventory();
        for (int i = 0; i < inv.size(); i++) {
            ItemStack stack = inv.getStack(i);
            if (stack.isEmpty()) {
                continue;
            }
            String name = stack.getName().getString();
            snapshot.merge(name, stack.getCount(), Integer::sum);
            if (Registries.ITEM.getId(stack.getItem()).getPath().contains("painting")) {
                painting.put(name, true);
            }
        }
        if (inventory != null && lastFoundMs > 0 && now - lastFoundMs <= ITEM_WINDOW_MS) {
            for (Map.Entry<String, Integer> e : snapshot.entrySet()) {
                int gained = e.getValue() - inventory.getOrDefault(e.getKey(), 0);
                if (gained > 0) {
                    boolean isPainting = painting.containsKey(e.getKey());
                    Stats.both(c -> {
                        Stats.add(c.itemsGot, e.getKey(), gained);
                        if (isPainting) {
                            c.paintings += gained;
                        }
                    });
                }
            }
        }
        inventory = snapshot;
    }

    // ------------------------------------------------------------------ Pokémon sortis

    private void tickPokemon(ClientWorld world, long now) {
        if (pokemonPending.isEmpty() && ticks % 20 != 0) {
            return;
        }
        Map<Integer, Entity> present = new HashMap<>();
        for (Entity entity : world.getEntities()) {
            if ("cobblemon:pokemon".equals(Registries.ENTITY_TYPE.getId(entity.getType()).toString())) {
                present.put(entity.getId(), entity);
                pokemonSeen.putIfAbsent(entity.getId(), now);
            }
        }
        pokemonSeen.keySet().retainAll(present.keySet());
        for (Iterator<PendingPokemon> it = pokemonPending.iterator(); it.hasNext();) {
            PendingPokemon p = it.next();
            Entity best = null;
            double bestDist = POKEMON_RADIUS * POKEMON_RADIUS;
            for (Entity entity : present.values()) {
                Long seen = pokemonSeen.get(entity.getId());
                if (seen == null || seen < p.timeMs() - 3000) {
                    continue;
                }
                double d = entity.getPos().squaredDistanceTo(p.pos());
                if (d < bestDist) {
                    bestDist = d;
                    best = entity;
                }
            }
            if (best != null) {
                pokemonSeen.put(best.getId(), 0L);
                String[] info = describe(best);
                boolean shiny = "true".equals(info[1]);
                Stats.both(c -> {
                    Stats.add(c.pokemonGot, info[0], 1);
                    if (shiny) {
                        Stats.add(c.shinyPokemonGot, info[0], 1);
                    }
                });
                it.remove();
            } else if (now - p.timeMs() > 4000) {
                it.remove();
            }
        }
    }

    /** @return [espèce, chromatique] ; lu par réflexion pour ne pas dépendre de Cobblemon à la compilation. */
    private static String[] describe(Entity entity) {
        try {
            Object pk = call(entity, "getPokemon");
            Object species = call(pk, "getSpecies");
            return new String[] { String.valueOf(call(species, "getName")), String.valueOf(call(pk, "getShiny")) };
        } catch (ReflectiveOperationException | RuntimeException e) {
            return new String[] { entity.getName().getString(), "false" };
        }
    }

    private static Object call(Object target, String method) throws ReflectiveOperationException {
        Method m = target.getClass().getMethod(method);
        return m.invoke(target);
    }

    // ------------------------------------------------------------------ utilitaires

    int activeNearby() {
        int n = 0;
        for (Spot s : known.values()) {
            if (distance(s) <= 64) {
                n++;
            }
        }
        return n;
    }

    private void clear() {
        known.clear();
        removed.clear();
        outcomes.clear();
        pokemonPending.clear();
        pokemonSeen.clear();
        inventory = null;
    }

    private double distance(Spot s) {
        return Math.sqrt(playerPos.squaredDistanceTo(s.pos().getX() + 0.5, s.pos().getY(), s.pos().getZ() + 0.5));
    }
}
