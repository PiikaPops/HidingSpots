package com.hidingspots;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;

/** Compteur de cachettes trouvées (et chromatiques) avec tableau de bord. */
public class HidingSpotsClient implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("hidingspots");

    private static final int GOLD = 0xFFD86E;
    private static final int PINK = 0xFF8AE0;

    private boolean soundHooked;
    private boolean openDashboard;
    private KeyBinding dashboardKey;
    private KeyBinding hudKey;

    @Override
    public void onInitializeClient() {
        dashboardKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.hidingspots.dashboard",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_K, "category.hidingspots"));
        hudKey = KeyBindingHelper.registerKeyBinding(new KeyBinding("key.hidingspots.hud",
                InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.hidingspots"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!soundHooked) {
                client.getSoundManager().registerListener(
                        (sound, set, range) -> FindTracker.INSTANCE.onSound(sound.getId()));
                soundHooked = true;
            }
            FindTracker.INSTANCE.tick(client);
            while (dashboardKey.wasPressed()) {
                openDashboard = true;
            }
            while (hudKey.wasPressed()) {
                Stats.setHud(!Stats.hud);
            }
            if (openDashboard && client.currentScreen == null) {
                openDashboard = false;
                client.setScreen(new DashboardScreen());
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Stats.maybeSave(true));

        ClientReceiveMessageEvents.GAME.register((message, overlay) -> FindTracker.INSTANCE.onMessage(message));

        HudRenderCallback.EVENT.register((ctx, tickCounter) -> {
            MinecraftClient client = MinecraftClient.getInstance();
            if (!Stats.hud || client.player == null || client.options.hudHidden || client.currentScreen != null) {
                return;
            }
            Text line = Text.literal("Cachettes ").withColor(GOLD)
                    .append(Text.literal(Integer.toString(Stats.session.found)).withColor(0xFFFFFF))
                    .append(Text.literal("  ✦ ").withColor(PINK))
                    .append(Text.literal(Integer.toString(Stats.session.shiny)).withColor(0xFFFFFF))
                    .append(Text.literal("   total " + Stats.total.found + " / ✦ " + Stats.total.shiny)
                            .withColor(0xAAAAAA));
            ctx.drawTextWithShadow(client.textRenderer, line, 4, 4, 0xFFFFFF);
        });

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(literal("hspots")
                .executes(ctx -> {
                    openDashboard = true; // ouvert au tick suivant, une fois le chat fermé
                    return 1;
                })
                .then(literal("hud").executes(ctx -> {
                    Stats.setHud(!Stats.hud);
                    ctx.getSource().sendFeedback(Text.literal("§7[HidingSpots] Compteur à l'écran "
                            + (Stats.hud ? "affiché." : "masqué.")));
                    return 1;
                }))
                .then(literal("reset")
                        .then(literal("session").executes(ctx -> {
                            Stats.resetSession();
                            ctx.getSource().sendFeedback(Text.literal("§e[HidingSpots] Compteurs de session remis à zéro."));
                            return 1;
                        }))
                        .then(literal("total").then(literal("confirmer").executes(ctx -> {
                            Stats.resetTotal();
                            Stats.resetSession();
                            ctx.getSource().sendFeedback(Text.literal("§c[HidingSpots] Tous les compteurs remis à zéro."));
                            return 1;
                        }))))));
    }
}
