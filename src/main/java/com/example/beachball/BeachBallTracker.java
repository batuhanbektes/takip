package com.example.beachball;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.authlib.properties.Property;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public class BeachBallTracker {

    public enum Phase {
        TRACKING,
        WAITING_AT_41,
        RETURNING_TO_CENTER,
        ACTIVATING_ITEM
    }

    private record Anchor(double x, double y, double z, float yaw) {
        double distSqTo(LocalPlayer player) {
            double dx = x - player.getX();
            double dz = z - player.getZ();
            return dx * dx + dz * dz;
        }
    }

    private final Config config;
    private final Map<Integer, Vec3> previousPositions = new HashMap<>();
    private final Map<Integer, Integer> activeTicks = new HashMap<>();
    private final boolean[] heldKeys = new boolean[4];

    private Phase phase = Phase.TRACKING;
    private Anchor anchor;

    private int trackedEntityId = -1;
    private Vec3 trackedEntityPos;
    private double trackedVerticalDelta;

    private int bounceCount = 0;
    private int targetBounceCount = 41;
    private int bounceDebounceTicks = 0;
    private int phaseTimer = 0;
    private int actionCooldown = 0;
    private int statusTick = 0;
    private boolean activatedThisCycle = false;

    private int glanceTicks = 0;
    // Kameranın sık sık küçük bakış hareketleri yapmasını önleyen uzun aralık.
    private int glanceCooldown = ThreadLocalRandom.current().nextInt(260, 421);
    private float glanceYaw = 0.0f;
    private float glanceYawRemaining = 0.0f;
    private float glanceYawStep = 1.8f;
    private float glancePitch = 0.0f;
    private float glanceBaseYaw = 0.0f;
    private float glanceBasePitch = 55.0f;
    private boolean glanceReturning = false;

    public BeachBallTracker(Config config) {
        this.config = config;
        this.glanceCooldown = randomCameraCooldown();
        this.targetBounceCount = randomTargetBounceCount();
    }

    public Phase getPhase() {
        return phase;
    }

    public int getBounceCount() {
        return bounceCount;
    }

    public void resetAnchor() {
        this.anchor = null;
    }

    public void reset(Minecraft client) {
        clearCycleState();
        releaseMovementKeys(client);
    }

    public void tick(Minecraft client) {
        if (client == null || client.player == null || client.level == null) {
            reset(client);
            return;
        }

        LocalPlayer player = client.player;
        if (actionCooldown > 0) {
            actionCooldown--;
        }

        if (isScreenOpen(client)) {
            releaseMovementKeys(client);
            return;
        }

        if (anchor == null) {
            anchor = configuredAnchor(player);
        }

        ArmorStand stand = locateTarget(client, player);
        if (phase == Phase.TRACKING && stand != null) {
            recordBounce(stand);
            if (bounceCount >= targetBounceCount) {
                enterWaitPhase(client, player);
                return;
            }
        }

        switch (phase) {
            case TRACKING -> runTracking(client, player, stand);
            case WAITING_AT_41 -> runWaiting(client, player);
            case RETURNING_TO_CENTER -> runReturnToAnchor(client, player);
            case ACTIVATING_ITEM -> runItemActivation(client, player);
        }
    }

    private Anchor configuredAnchor(LocalPlayer player) {
        String coordinates = config.anchorCoordinates == null ? "" : config.anchorCoordinates.trim();
        if (!coordinates.isEmpty()) {
            try {
                String[] parts = coordinates.split("[,;\\s]+");
                if (parts.length == 3) {
                    double x = Double.parseDouble(parts[0]);
                    double y = Double.parseDouble(parts[1]);
                    double z = Double.parseDouble(parts[2]);
                    if (Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)) {
                        return new Anchor(x, y, z, player.getYRot());
                    }
                }
            } catch (NumberFormatException ignored) {
                // Geçersiz girişte güvenli biçimde mevcut oyuncu konumuna dön.
            }
            sendStatus(Minecraft.getInstance(), "Başlangıç koordinatı geçersiz; mevcut konum kullanılacak. X,Y,Z girin.");
        }
        return new Anchor(player.getX(), player.getY(), player.getZ(), player.getYRot());
    }

    private void enterWaitPhase(Minecraft client, LocalPlayer player) {
        phase = Phase.WAITING_AT_41;
        phaseTimer = (int) Math.round(config.postCycleWaitSeconds * 20.0);
        trackedEntityId = -1;
        trackedEntityPos = null;
        resetGlance();
        releaseMovementKeys(client);
        sendStatus(client, String.format("Sekme %d/%d tamamlandı | %.1f sn bekleniyor", bounceCount, targetBounceCount, phaseTimer / 20.0));
    }

    private void runTracking(Minecraft client, LocalPlayer player, ArmorStand stand) {
        if (stand == null) {
            releaseMovementKeys(client);
            sendStatus(client, buildDiagnosis(client, player));
            return;
        }

        Vec3 currentPos = stand.position();
        Vec3 velocity = computeVelocity(stand, currentPos);
        trackedEntityId = stand.getId();
        trackedEntityPos = currentPos;

        updateOccasionalCameraMove(player);

        double predictTicks = velocity.y < -0.01
                ? Mth.clamp((currentPos.y - player.getY()) / -velocity.y, 0.0, getDouble("maxPrediction", 12.0))
                : getDouble("defaultPrediction", 4.0);

        double targetX = currentPos.x + velocity.x * predictTicks;
        double targetZ = currentPos.z + velocity.z * predictTicks;

        Vec3 motion = player.getDeltaMovement();
        double brake = getDouble("brakeTicks", 2.0);
        double dx = targetX - (player.getX() + motion.x * brake);
        double dz = targetZ - (player.getZ() + motion.z * brake);

        applyMovementKeys(client, player, dx, dz, getDouble("deadzone", 0.25));
        sendStatus(client, formatTrackingStatus(player, stand));
    }

    private void runWaiting(Minecraft client, LocalPlayer player) {
        releaseMovementKeys(client);
        resetGlance();
        phaseTimer--;
        sendStatus(client, String.format("Sekme %d/%d | Bekleniyor: %.1f sn", bounceCount, targetBounceCount, Math.max(0, phaseTimer) / 20.0));
        if (phaseTimer <= 0) {
            if (config.useItemAfterCycle) {
                phase = Phase.RETURNING_TO_CENTER;
                activatedThisCycle = false;
            } else {
                clearCycleState();
                sendStatus(client, "Bekleme tamamlandı; yeni eşya kullanılmadan devam ediliyor.");
            }
        }
    }

    private void runReturnToAnchor(Minecraft client, LocalPlayer player) {
        double distSq = anchor.distSqTo(player);
        double tolerance = 0.45;

        if (distSq <= tolerance * tolerance) {
            releaseMovementKeys(client);
            rotateGradually(player, anchor.yaw(), 50.0f, 8.0f);
            phase = Phase.ACTIVATING_ITEM;
            phaseTimer = 3;
            activatedThisCycle = false;
            return;
        }

        double dx = anchor.x() - player.getX();
        double dz = anchor.z() - player.getZ();
        float yawToCenter = (float) Math.toDegrees(Math.atan2(-dx, dz));
        rotateGradually(player, yawToCenter, 44.0f, 7.0f);
        applyMovementKeys(client, player, dx, dz, tolerance * 0.6);
        sendStatus(client, String.format("Merkeze dönüş: %.1f blok", Math.sqrt(distSq)));
    }

    private void runItemActivation(Minecraft client, LocalPlayer player) {
        releaseMovementKeys(client);

        if (!activatedThisCycle && actionCooldown == 0) {
            if (equipHotbarItem(player) && triggerRightClick(client, player)) {
                activatedThisCycle = true;
                actionCooldown = 10;
                sendStatus(client, "Yeni eşya sağ tıkla aktif edildi.");
            } else {
                sendStatus(client, "Aktif edilecek eşya bulunamadı.");
                clearCycleState();
                return;
            }
        }

        if (activatedThisCycle && --phaseTimer <= 0) {
            clearCycleState();
        }
    }

    private Vec3 computeVelocity(ArmorStand stand, Vec3 currentPos) {
        if (stand.getId() != trackedEntityId || trackedEntityPos == null) {
            return Vec3.ZERO;
        }
        Vec3 delta = currentPos.subtract(trackedEntityPos);
        double limit = getDouble("teleportLimit", 4.0);
        return delta.lengthSqr() > limit * limit ? Vec3.ZERO : delta;
    }

    private void recordBounce(ArmorStand stand) {
        if (stand.getId() != trackedEntityId || trackedEntityPos == null) {
            trackedVerticalDelta = 0.0;
            bounceDebounceTicks = 0;
            return;
        }
        if (bounceDebounceTicks > 0) {
            bounceDebounceTicks--;
        }
        double vy = stand.getY() - trackedEntityPos.y;
        // Küçük sunucu/tick farklarında da tepe noktasındaki yön değişimini yakala.
        if (bounceDebounceTicks == 0 && trackedVerticalDelta < -0.005 && vy > 0.005) {
            bounceCount++;
            bounceDebounceTicks = 4;
        }
        trackedVerticalDelta = vy;
    }

    /** F5 görünümünde sürekli hedefe kilitlenmek yerine yalnızca aralıklı, belirgin bakış hareketi. */
    private void updateOccasionalCameraMove(LocalPlayer player) {
        if (glanceTicks > 0) {
            glanceTicks--;
            float targetPitch = glanceReturning ? glanceBasePitch : Mth.clamp(glanceBasePitch + glancePitch, 35.0f, 75.0f);
            if (glanceReturning) {
                rotateTrackingCamera(player, Mth.wrapDegrees(glanceBaseYaw), targetPitch);
            } else {
                float yawStep = Mth.clamp(glanceYawRemaining, -glanceYawStep, glanceYawStep);
                player.setYRot(Mth.wrapDegrees(player.getYRot() + yawStep));
                glanceYawRemaining -= yawStep;
                float pitchDifference = targetPitch - player.getXRot();
                if (Math.abs(pitchDifference) > 0.15f) {
                    player.setXRot(Mth.clamp(player.getXRot() + Mth.clamp(pitchDifference, -1.2f, 1.2f), 35.0f, 75.0f));
                }
            }
            if (glanceTicks == 0 && !glanceReturning) {
                glanceReturning = true;
                glanceTicks = Math.max(4, (int) Math.round(config.cameraMoveSeconds * 10));
            } else if (glanceTicks == 0) {
                glanceReturning = false;
                glanceYaw = glancePitch = 0.0f;
                glanceCooldown = randomCameraCooldown();
            }
            return;
        }

        if (glanceCooldown > 0) {
            glanceCooldown--;
            return;
        }

        ThreadLocalRandom rng = ThreadLocalRandom.current();
        glanceBaseYaw = player.getYRot();
        glanceBasePitch = player.getXRot();
        double glanceMagnitude = rng.nextDouble(1.0, Math.max(1.01, config.cameraAngle));
        glanceYaw = (float) (rng.nextBoolean() ? glanceMagnitude : -glanceMagnitude);
        glanceYawRemaining = glanceYaw;
        glanceYawStep = Math.max(1.8f, Math.abs(glanceYaw) / Math.max(4, (int) Math.round(config.cameraMoveSeconds * 10)));
        glancePitch = (float) rng.nextDouble(-Math.min(4.0, config.cameraAngle / 2.0), Math.min(4.0, config.cameraAngle / 2.0));
        glanceTicks = Math.max(4, (int) Math.round(config.cameraMoveSeconds * 10));
    }

    private int randomCameraCooldown() {
        int min = Math.max(1, (int) Math.round(config.cameraIntervalMinSeconds * 20));
        int max = Math.max(min, (int) Math.round(config.cameraIntervalMaxSeconds * 20));
        return ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    private void resetGlance() {
        glanceTicks = 0;
        glanceYaw = 0.0f;
        glanceYawRemaining = 0.0f;
        glanceYawStep = 1.8f;
        glancePitch = 0.0f;
        glanceReturning = false;
    }

    private void rotateTrackingCamera(LocalPlayer player, float targetYaw, float targetPitch) {
        float yawDifference = Mth.wrapDegrees(targetYaw - player.getYRot());
        float pitchDifference = targetPitch - player.getXRot();
        if (Math.abs(yawDifference) > 0.15f) {
            player.setYRot(Mth.wrapDegrees(player.getYRot() + Mth.clamp(yawDifference, -1.8f, 1.8f)));
        }
        if (Math.abs(pitchDifference) > 0.15f) {
            player.setXRot(Mth.clamp(player.getXRot() + Mth.clamp(pitchDifference, -1.2f, 1.2f), 35.0f, 75.0f));
        }
    }

    private void rotateGradually(LocalPlayer player, float targetYaw, float targetPitch, float maxStep) {
        float yawDelta = Mth.clamp(Mth.wrapDegrees(targetYaw - player.getYRot()), -maxStep, maxStep);
        float pitchDelta = Mth.clamp(targetPitch - player.getXRot(), -maxStep * 0.7f, maxStep * 0.7f);

        player.setYRot(Mth.wrapDegrees(player.getYRot() + yawDelta));
        player.setXRot(Mth.clamp(player.getXRot() + pitchDelta, 35.0f, 75.0f));
    }

    private boolean equipHotbarItem(LocalPlayer player) {
        Inventory inventory = player.getInventory();
        String wantedId = getString("activationItemId", "");
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty() && !stack.is(Items.AIR)) {
                if (wantedId.isBlank() || BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(wantedId)) {
                    inventory.setSelectedSlot(slot);
                    return true;
                }
            }
        }
        return false;
    }

    private boolean triggerRightClick(Minecraft client, LocalPlayer player) {
        if (client.gameMode == null) {
            return false;
        }
        client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        player.swing(InteractionHand.MAIN_HAND);
        return true;
    }

    private void applyMovementKeys(Minecraft client, LocalPlayer player, double dx, double dz, double deadzone) {
        double yawRad = Math.toRadians(player.getYRot());
        double sin = Math.sin(yawRad);
        double cos = Math.cos(yawRad);

        double forward = dx * -sin + dz * cos;
        double right = dx * -cos + dz * -sin;

        KeyMapping[] keys = movementKeys(client);
        setKeyState(keys, 0, forward > deadzone);
        setKeyState(keys, 1, forward < -deadzone);
        setKeyState(keys, 2, right < -deadzone);
        setKeyState(keys, 3, right > deadzone);
    }

    private void releaseMovementKeys(Minecraft client) {
        if (client == null || client.options == null) {
            return;
        }
        KeyMapping[] keys = movementKeys(client);
        for (int i = 0; i < keys.length; i++) {
            setKeyState(keys, i, false);
        }
    }

    private static KeyMapping[] movementKeys(Minecraft client) {
        return new KeyMapping[] {
                client.options.keyUp,
                client.options.keyDown,
                client.options.keyLeft,
                client.options.keyRight
        };
    }

    private void setKeyState(KeyMapping[] keys, int index, boolean down) {
        if (down) {
            keys[index].setDown(true);
            heldKeys[index] = true;
        } else if (heldKeys[index]) {
            keys[index].setDown(false);
            heldKeys[index] = false;
        }
    }

    private boolean isScreenOpen(Minecraft client) {
        try {
            Object gui = client.gui;
            if (gui != null) {
                Method m = gui.getClass().getMethod("screen");
                return m.invoke(gui) != null;
            }
        } catch (ReflectiveOperationException ignored) {
            // Fallback aşağıda
        }
        try {
            Field screenField = client.getClass().getField("screen");
            return screenField.get(client) != null;
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }

    private int randomTargetBounceCount() {
        int min = Math.max(1, Math.min(200, config.bounceMin));
        int max = Math.max(min, Math.min(200, config.bounceMax));
        return ThreadLocalRandom.current().nextInt(min, max + 1);
    }

    private void clearCycleState() {
        phase = Phase.TRACKING;
        bounceCount = 0;
        targetBounceCount = randomTargetBounceCount();
        bounceDebounceTicks = 0;
        phaseTimer = 0;
        activatedThisCycle = false;
        trackedEntityId = -1;
        trackedEntityPos = null;
        trackedVerticalDelta = 0.0;
        resetGlance();
        glanceCooldown = randomCameraCooldown();
    }

    private String formatTrackingStatus(LocalPlayer player, ArmorStand stand) {
        String dirs = (heldKeys[0] ? "ileri " : "")
                + (heldKeys[1] ? "geri " : "")
                + (heldKeys[2] ? "sol " : "")
                + (heldKeys[3] ? "sağ" : "");
        return String.format("Sekme %d/%d | %.1f blok | %s",
                bounceCount,
                targetBounceCount,
                Math.sqrt(stand.distanceToSqr(player)),
                dirs.isBlank() ? "hizalı" : dirs.trim());
    }

    private void sendStatus(Minecraft client, String text) {
        if (!getBoolean("showStatus", true) || statusTick++ % 10 != 0) {
            return;
        }
        if (client == null || client.gui == null) {
            return;
        }
        Component msg = Component.literal(text);
        try {
            Method m = client.gui.getClass().getMethod("setOverlayMessage", Component.class, boolean.class);
            m.invoke(client.gui, msg, false);
        } catch (ReflectiveOperationException ignored) {
            // Overlay metodu yoksa sessizce geç
        }
    }

    private List<ArmorStand> nearbyStands(Minecraft client, LocalPlayer player) {
        double r = getDouble("searchRadius", 8.0);
        double h = getDouble("searchHeight", 6.0);
        return client.level.getEntitiesOfClass(
                ArmorStand.class,
                player.getBoundingBox().inflate(r, h, r),
                stand -> {
                    double dx = stand.getX() - player.getX();
                    double dz = stand.getZ() - player.getZ();
                    return stand.isAlive() && dx * dx + dz * dz <= r * r;
                });
    }

    private String buildDiagnosis(Minecraft client, LocalPlayer player) {
        List<ArmorStand> stands = nearbyStands(client, player);
        if (stands.isEmpty()) return "Yakında ArmorStand yok";
        if (stands.stream().anyMatch(this::matchesFilter)) return "Hedef duruyor, hareket bekleniyor";
        long heads = stands.stream().filter(stand -> !headItem(stand).isEmpty()).count();
        return stands.size() + " ArmorStand var, " + heads + " tanesi oyuncu kafalı; filtreye uyan yok";
    }

    private ArmorStand locateTarget(Minecraft client, LocalPlayer player) {
        List<ArmorStand> candidates = new ArrayList<>();
        for (ArmorStand stand : nearbyStands(client, player)) {
            if (!matchesFilter(stand)) continue;
            Vec3 prev = previousPositions.put(stand.getId(), stand.position());
            int remaining = activeTicks.getOrDefault(stand.getId(), 0) - 1;
            if (prev != null && prev.distanceToSqr(stand.position()) > 0.0004) {
                remaining = 10;
            }
            activeTicks.put(stand.getId(), Math.max(remaining, 0));
            if (remaining > 0) {
                candidates.add(stand);
            }
        }
        for (ArmorStand candidate : candidates) {
            if (candidate.getId() == trackedEntityId) {
                return candidate;
            }
        }
        return candidates.stream()
                .min(Comparator.comparingDouble(stand -> stand.distanceToSqr(player)))
                .orElse(null);
    }

    private static ItemStack headItem(ArmorStand stand) {
        ItemStack head = stand.getItemBySlot(EquipmentSlot.HEAD);
        if (!head.is(Items.PLAYER_HEAD)) {
            head = stand.getMainHandItem();
        }
        return head.is(Items.PLAYER_HEAD) ? head : ItemStack.EMPTY;
    }

    private boolean matchesFilter(ArmorStand stand) {
        ItemStack head = headItem(stand);
        if (getBoolean("requireHead", true) && head.isEmpty()) return false;

        String nameFilter = getString("nameFilter", "");
        if (!nameFilter.isEmpty()) {
            boolean customMatches = stand.getCustomName() != null
                    && stand.getCustomName().getString().contains(nameFilter);
            if (!customMatches && !head.getHoverName().getString().contains(nameFilter)) {
                return false;
            }
        }

        String textureFilter = getString("textureFilter", "");
        return textureFilter.isEmpty() || matchesTexture(head, textureFilter);
    }

    private boolean matchesTexture(ItemStack head, String textureFilter) {
        Object profile = head.get(DataComponents.PROFILE);
        if (profile == null) return false;

        try {
            Method partial = profile.getClass().getMethod("partialProfile");
            Object gameProfile = partial.invoke(profile);
            Method propsMethod = gameProfile.getClass().getMethod("properties");
            Object propertyMap = propsMethod.invoke(gameProfile);
            Method getMethod = propertyMap.getClass().getMethod("get", Object.class);
            Object rawProps = getMethod.invoke(propertyMap, "textures");

            if (rawProps instanceof Collection<?> props) {
                for (Object item : props) {
                    if (item instanceof Property prop) {
                        try {
                            String decoded = new String(Base64.getDecoder().decode(prop.value()), StandardCharsets.UTF_8);
                            if (decoded.contains(textureFilter)) {
                                return true;
                            }
                        } catch (IllegalArgumentException ignored) {
                            // Bozuk Base64 atlanır
                        }
                    }
                }
            }
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
        return false;
    }

    private double getDouble(String fieldName, double fallback) {
        Object val = readField(fieldName);
        return val instanceof Number n ? n.doubleValue() : fallback;
    }

    private boolean getBoolean(String fieldName, boolean fallback) {
        Object val = readField(fieldName);
        return val instanceof Boolean b ? b : fallback;
    }

    private String getString(String fieldName, String fallback) {
        Object val = readField(fieldName);
        return val instanceof String s ? s : fallback;
    }

    private Object readField(String fieldName) {
        if (config == null) return null;
        try {
            Field f = config.getClass().getField(fieldName);
            return f.get(config);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }
}
