package com.example.beachball;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class ConfigScreen extends Screen {
    private final Config config;

    public ConfigScreen(Config config) {
        super(Component.literal("BeachBall Tracker Ayarları (açıklama için üstüne gel)"));
        this.config = config;
    }

    @Override
    protected void init() {
        number(0, "Yarıçap", "Hedefin yatayda aranacağı mesafe (blok).",
                () -> config.searchRadius, v -> config.searchRadius = v, 1, 2, 64);
        number(1, "Yükseklik", "Hedefin yukarıda/aşağıda aranacağı mesafe (blok). Top yüksekteyse artır.",
                () -> config.searchHeight, v -> config.searchHeight = v, 5, 5, 100);
        number(2, "Tolerans", "Bu kadar yakınsan hizalanmış sayılırsın. Titriyorsa artır.",
                () -> config.deadzone, v -> config.deadzone = v, 0.05, 0.05, 2);
        number(3, "Tahmin", "Hedef düşmüyorken kaç tick ilerisine gidileceği. 20 tick = 1 sn.",
                () -> config.defaultPrediction, v -> config.defaultPrediction = v, 1, 0, 20);
        number(4, "Maks. tahmin", "Düşerken en fazla kaç tick ilerisi hesaplanır. Geride kalıyorsan artır.",
                () -> config.maxPrediction, v -> config.maxPrediction = v, 1, 0, 40);
        number(5, "Fren", "Tuş bırakınca oluşan kaymayı hesaba katar. Hedefi geçiyorsan artır.",
                () -> config.brakeTicks, v -> config.brakeTicks = v, 0.5, 0, 6);
        number(6, "Işınlanma", "Bir tick'te bundan büyük sıçrama hız hesabına katılmaz (blok).",
                () -> config.teleportLimit, v -> config.teleportLimit = v, 0.5, 1, 20);

        toggle(7, "Kafa şartı", "Açık: yalnızca oyuncu kafalı ArmorStand. Kapalı: en yakın ArmorStand.",
                config.requireHead, v -> config.requireHead = v);
        toggle(8, "Durum yazısı", "Modun ne gördüğünü ve neden hareket etmediğini ekranda gösterir.",
                config.showStatus, v -> config.showStatus = v);

        text(9, "İsim filtresi", "Adında bu metin geçen hedefi seçer. Boşsa kapalı.",
                config.nameFilter, v -> config.nameFilter = v);
        text(10, "Skin filtresi", "Skin URL'sinde bu metin geçen kafayı seçer. Boşsa kapalı.",
                config.textureFilter, v -> config.textureFilter = v);

        addRenderableWidget(Button.builder(Component.literal("Varsayılanlar"), b -> {
            Config d = new Config();
            config.searchRadius = d.searchRadius;
            config.searchHeight = d.searchHeight;
            config.deadzone = d.deadzone;
            config.defaultPrediction = d.defaultPrediction;
            config.maxPrediction = d.maxPrediction;
            config.brakeTicks = d.brakeTicks;
            config.teleportLimit = d.teleportLimit;
            config.requireHead = d.requireHead;
            config.showStatus = d.showStatus;
            config.nameFilter = d.nameFilter;
            config.textureFilter = d.textureFilter;
            rebuildWidgets();
        }).bounds(width / 2 - 155, 180, 150, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Bitti"), b -> onClose())
                .bounds(width / 2 + 5, 180, 150, 20).build());
    }

    private int cellX(int index) {
        return index % 2 == 0 ? width / 2 - 155 : width / 2 + 5;
    }

    private static int cellY(int index) {
        return 28 + (index / 2) * 24;
    }

    private void number(int index, String label, String help, DoubleSupplier get, DoubleConsumer set,
                        double step, double min, double max) {
        int x = cellX(index);
        int y = cellY(index);
        Button value = Button.builder(format(label, get.getAsDouble()), b -> { })
                .bounds(x + 22, y, 106, 20).tooltip(Tooltip.create(Component.literal(help))).build();

        for (int sign : new int[] {-1, 1}) {
            addRenderableWidget(Button.builder(Component.literal(sign < 0 ? "-" : "+"), b -> {
                double next = Math.round((get.getAsDouble() + sign * step) * 100) / 100.0;
                set.accept(Math.max(min, Math.min(max, next)));
                value.setMessage(format(label, get.getAsDouble()));
            }).bounds(sign < 0 ? x : x + 130, y, 20, 20).tooltip(Tooltip.create(Component.literal(help))).build());
        }
        addRenderableWidget(value);
    }

    private static Component format(String label, double value) {
        return Component.literal(label + ": " + String.format(Locale.ROOT, "%.2f", value));
    }

    private void toggle(int index, String label, String help, boolean initial, Consumer<Boolean> set) {
        boolean[] state = {initial};
        addRenderableWidget(Button.builder(toggleText(label, initial), b -> {
            state[0] = !state[0];
            set.accept(state[0]);
            b.setMessage(toggleText(label, state[0]));
        }).bounds(cellX(index), cellY(index), 150, 20).tooltip(Tooltip.create(Component.literal(help))).build());
    }

    private static Component toggleText(String label, boolean on) {
        return Component.literal(label + ": " + (on ? "Açık" : "Kapalı"));
    }

    private void text(int index, String label, String help, String initial, Consumer<String> set) {
        EditBox box = new EditBox(font, cellX(index), cellY(index), 150, 20, Component.literal(label));
        box.setMaxLength(128);
        box.setValue(initial);
        box.setHint(Component.literal(label));
        box.setTooltip(Tooltip.create(Component.literal(help)));
        box.setResponder(set);
        addRenderableWidget(box);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        graphics.centeredText(font, title, width / 2, 12, -1);
    }

    @Override
    public void removed() {
        config.save();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
