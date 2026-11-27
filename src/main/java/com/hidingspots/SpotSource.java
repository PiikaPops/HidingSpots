package com.hidingspots;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ConcurrentModificationException;
import java.util.HashMap;
import java.util.Map;

import net.minecraft.util.math.BlockPos;

/**
 * Lit par réflexion la liste des cachettes que TropimodClient garde en mémoire
 * (ClientRustlingSpots.active). Aucun paquet n'est intercepté ni envoyé.
 */
final class SpotSource {
    record Spot(int id, BlockPos pos, String family, boolean shiny) {
    }

    private static final String HOLDER = "fr.erusel.tropimodclient.client.render.spot.ClientRustlingSpots";

    private static boolean resolved;
    private static String failure;
    private static Field activeField;
    private static Method patchSpot;
    private static Method spotId;
    private static Method spotPos;
    private static Method spotFamily;
    private static Method spotShiny;

    private SpotSource() {
    }

    /** Raison de l'indisponibilité, ou null si la lecture fonctionne. */
    static String failure() {
        return failure;
    }

    /** Instantané id -> cachette, ou null si TropimodClient est introuvable. */
    static Map<Integer, Spot> read() {
        if (!resolved) {
            resolve();
        }
        if (failure != null) {
            return null;
        }
        try {
            Map<?, ?> active = (Map<?, ?>) activeField.get(null);
            Map<Integer, Spot> out = new HashMap<>();
            for (Object patch : active.values()) {
                if (patchSpot == null) {
                    patchSpot = patch.getClass().getDeclaredMethod("spot");
                    patchSpot.setAccessible(true);
                }
                Object spot = patchSpot.invoke(patch);
                if (spotId == null) {
                    Class<?> c = spot.getClass();
                    spotId = c.getMethod("id");
                    spotPos = c.getMethod("pos");
                    spotFamily = c.getMethod("family");
                    spotShiny = c.getMethod("shiny");
                }
                int id = (Integer) spotId.invoke(spot);
                out.put(id, new Spot(id, ((BlockPos) spotPos.invoke(spot)).toImmutable(),
                        ((Enum<?>) spotFamily.invoke(spot)).name(), (Boolean) spotShiny.invoke(spot)));
            }
            return out;
        } catch (ConcurrentModificationException e) {
            return null; // réessai au tick suivant
        } catch (ReflectiveOperationException | RuntimeException e) {
            failure = e.toString();
            HidingSpotsClient.LOG.error("Lecture des cachettes impossible", e);
            return null;
        }
    }

    private static void resolve() {
        resolved = true;
        try {
            Class<?> holder = Class.forName(HOLDER);
            activeField = holder.getDeclaredField("active");
            activeField.setAccessible(true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            failure = "TropimodClient introuvable ou incompatible (" + e + ")";
            HidingSpotsClient.LOG.error(failure);
        }
    }
}
