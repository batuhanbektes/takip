package com.example.beachball;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

public class BeachBallModClient implements ClientModInitializer {
    public static final String MOD_ID = "beachballtracker";

    private final Config config = Config.load();
    private final BeachBallTracker tracker = new BeachBallTracker(config);
    private KeyMapping menuKey;
    private KeyMapping toggleKey;
    private boolean enabled;

    @Override
    public void onInitializeClient() {
        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(MOD_ID, "main"));

        // K tek menüdür: takip ve tüm davranış ayarları aynı ekrandan yönetilir.
        menuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.beachballtracker.menu",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_K,
                category));

        toggleKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.beachballtracker.toggle",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_R,
                category));

        ClientTickEvents.END_CLIENT_TICK.register(this::onEndTick);
    }

    private void onEndTick(Minecraft client) {
        while (menuKey.consumeClick()) {
            tracker.reset(client);
            client.gui.setScreen(new ConfigScreen(config));
        }

        while (toggleKey.consumeClick()) {
            if (client.player == null) continue;
            enabled = !enabled;
            if (!enabled) tracker.reset(client);
            client.player.sendOverlayMessage(Component.literal(
                    "BeachBall Tracker: " + (enabled ? "§aAÇIK" : "§cKAPALI")));
        }

        // Dünyadan çıkınca mod kendiliğinden kapanır.
        if (client.player == null || client.level == null) {
            enabled = false;
            tracker.reset(client);
            return;
        }

        if (enabled) tracker.tick(client);
    }
}
