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
        super(Component.literal("BeachBall Tracker - Tüm Ayarlar (K)"));
        this.config = config;
    }

    @Override
    protected void init() {
        number(0, "Yarıçap", "Hedefin yatay arama mesafesi (blok).", () -> config.searchRadius, v -> config.searchRadius = v, 1, 2, 64);
        number(1, "Yükseklik", "Hedefin dikey arama mesafesi (blok).", () -> config.searchHeight, v -> config.searchHeight = v, 5, 5, 100);
        number(2, "Tolerans", "Hizalanmış sayılmak için hedefe yakınlık eşiği.", () -> config.deadzone, v -> config.deadzone = v, 0.05, 0.05, 2);
        number(3, "Tahmin", "Hedef yükselirken tahmin süresi (tick).", () -> config.defaultPrediction, v -> config.defaultPrediction = v, 1, 0, 20);
        number(4, "Maks. tahmin", "Hedef düşerken en fazla tahmin süresi (tick).", () -> config.maxPrediction, v -> config.maxPrediction = v, 1, 0, 40);
        number(5, "Fren", "Hareket tuşları bırakıldığında kayma telafisi.", () -> config.brakeTicks, v -> config.brakeTicks = v, 0.5, 0, 6);
        number(6, "Işınlanma", "Bu mesafeden büyük sıçramalar hız hesabından çıkarılır.", () -> config.teleportLimit, v -> config.teleportLimit = v, 0.5, 1, 20);
        toggle(7, "Kafa şartı", "Yalnızca oyuncu kafalı ArmorStand hedef alınır.", config.requireHead, v -> config.requireHead = v);
        toggle(8, "Durum yazısı", "Sektirme sayacı ve durum mesajlarını gösterir.", config.showStatus, v -> config.showStatus = v);
        text(9, "İsim filtresi", "Hedef adında aranacak metin. Boşsa kapalı.", config.nameFilter, v -> config.nameFilter = v);
        text(10, "Skin filtresi", "Skin URL'sinde aranacak metin. Boşsa kapalı.", config.textureFilter, v -> config.textureFilter = v);

        number(11, "Min. sektirme", "Her döngüde hedeflenecek minimum sektirme.", () -> config.bounceMin, v -> config.bounceMin = (int) Math.round(v), 1, 1, 200);
        number(12, "Maks. sektirme", "Her döngüde hedeflenecek maksimum sektirme.", () -> config.bounceMax, v -> config.bounceMax = (int) Math.round(v), 1, config.bounceMin, 200);
        number(13, "Kamera min sn", "İki kısa kamera hareketi arasındaki minimum süre.", () -> config.cameraIntervalMinSeconds, v -> config.cameraIntervalMinSeconds = v, 1, 1, 120);
        number(14, "Kamera maks sn", "İki kısa kamera hareketi arasındaki maksimum süre.", () -> config.cameraIntervalMaxSeconds, v -> config.cameraIntervalMaxSeconds = v, 1, config.cameraIntervalMinSeconds, 180);
        number(15, "Kamera açısı", "Ara sıra yapılacak bakışın açısı (derece, en fazla 360).", () -> config.cameraAngle, v -> config.cameraAngle = v, 1, 1, 360);
        number(16, "Kamera süresi", "Bakış hareketinin süresi (saniye).", () -> config.cameraMoveSeconds, v -> config.cameraMoveSeconds = v, 0.1, 0.1, 3);
        number(17, "Bitiş bekleme", "Sektirme bitince yeni eşya kullanmadan beklenecek süre (saniye).", () -> config.postCycleWaitSeconds, v -> config.postCycleWaitSeconds = v, 1, 0, 60);
        toggle(18, "Bitişte eşya kullan", "Kapalı: bekleme sonrası doğrudan yeni sektirme döngüsüne geçer.", config.useItemAfterCycle, v -> config.useItemAfterCycle = v);
        text(19, "Başlangıç koordinatı X,Y,Z", "Döngü sonunda dönülecek koordinat. Örnek: 100,64,-25. Boş bırakılırsa ilk konum kullanılır.", config.anchorCoordinates, v -> config.anchorCoordinates = v);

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
            config.bounceMin = d.bounceMin;
            config.bounceMax = d.bounceMax;
            config.cameraIntervalMinSeconds = d.cameraIntervalMinSeconds;
            config.cameraIntervalMaxSeconds = d.cameraIntervalMaxSeconds;
            config.cameraAngle = d.cameraAngle;
            config.anchorCoordinates = d.anchorCoordinates;
            config.cameraMoveSeconds = d.cameraMoveSeconds;
            config.postCycleWaitSeconds = d.postCycleWaitSeconds;
            config.useItemAfterCycle = d.useItemAfterCycle;
            config.save();
            rebuildWidgets();
        }).bounds(width / 2 - 155, 198, 150, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Kaydet ve kapat"), b -> onClose())
                .bounds(width / 2 + 5, 198, 150, 20).build());
    }

    private int cellX(int index) {
        int column = index % 3;
        return width / 2 - 232 + column * 156;
    }

    private static int cellY(int index) {
        return 27 + (index / 3) * 24;
    }

    private void number(int index, String label, String help, DoubleSupplier get, DoubleConsumer set,
                        double step, double min, double max) {
        int x = cellX(index);
        int y = cellY(index);
        Button value = Button.builder(format(label, get.getAsDouble()), b -> { })
                .bounds(x + 22, y, 110, 20).tooltip(Tooltip.create(Component.literal(help))).build();
        for (int sign : new int[] {-1, 1}) {
            addRenderableWidget(Button.builder(Component.literal(sign < 0 ? "-" : "+"), b -> {
                double next = Math.round((get.getAsDouble() + sign * step) * 100) / 100.0;
                set.accept(Math.max(min, Math.min(max, next)));
                value.setMessage(format(label, get.getAsDouble()));
            }).bounds(sign < 0 ? x : x + 134, y, 20, 20).tooltip(Tooltip.create(Component.literal(help))).build());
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
