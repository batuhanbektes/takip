package com.example.beachball;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import net.fabricmc.loader.api.FabricLoader;

/** config/beachballtracker.json dosyasında saklanan ayarlar. */
public class Config {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("beachballtracker.json");

    public double searchRadius = 10;
    public double searchHeight = 30;
    public double deadzone = 0.3;
    public double defaultPrediction = 3;
    public double maxPrediction = 10;
    public double brakeTicks = 2;
    public double teleportLimit = 3;
    public int bounceMin = 41;
    public int bounceMax = 43;
    public double cameraIntervalMinSeconds = 5;
    public double cameraIntervalMaxSeconds = 10;
    public double cameraAngle = 9;
    /** Boş bırakılırsa ilk etkinleştirme konumu kullanılır; biçim: X,Y,Z. */
    public String anchorCoordinates = "";
    public double cameraMoveSeconds = 0.6;
    public double postCycleWaitSeconds = 3;
    public boolean useItemAfterCycle = false;
    public boolean requireHead = true;
    public boolean showStatus = true;
    public String nameFilter = "";
    public String textureFilter = "";

    public static Config load() {
        try {
            if (Files.exists(FILE)) {
                Config config = GSON.fromJson(Files.readString(FILE), Config.class);
                if (config != null) {
                    if (config.nameFilter == null) config.nameFilter = "";
                    if (config.textureFilter == null) config.textureFilter = "";
                    config.bounceMin = Math.max(1, Math.min(200, config.bounceMin));
                    config.bounceMax = Math.max(config.bounceMin, Math.min(200, config.bounceMax));
                    config.cameraIntervalMinSeconds = Math.max(1, Math.min(120, config.cameraIntervalMinSeconds));
                    config.cameraIntervalMaxSeconds = Math.max(config.cameraIntervalMinSeconds, Math.min(180, config.cameraIntervalMaxSeconds));
                    config.cameraAngle = Math.max(1, Math.min(360, config.cameraAngle));
                    if (config.anchorCoordinates == null) config.anchorCoordinates = "";
                    config.cameraMoveSeconds = Math.max(0.1, Math.min(3, config.cameraMoveSeconds));
                    config.postCycleWaitSeconds = Math.max(0, Math.min(60, config.postCycleWaitSeconds));
                    return config;
                }
            }
        } catch (IOException | JsonParseException e) {
            System.err.println("[BeachBallTracker] Ayarlar okunamadı: " + e.getMessage());
        }
        return new Config();
    }

    public void save() {
        try {
            Files.writeString(FILE, GSON.toJson(this));
        } catch (IOException e) {
            System.err.println("[BeachBallTracker] Ayarlar kaydedilemedi: " + e.getMessage());
        }
    }
}
