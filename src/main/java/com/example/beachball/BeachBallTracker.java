package com.example.beachball;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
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
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;

public class BeachBallTracker {

    public enum Phase {
        TRACKING,
        WAITING_AT_41,
        RETURNING_TO_CENTER,
        ACTIVATING_ITEM
    }

    private final Config config;
    private int statusTimer;
    private final Map<Integer, Vec3> seen = new HashMap<>();
    private final Map<Integer, Integer> moving = new HashMap<>();

    private int lastTargetId = -1;
    private Vec3 lastTargetPos;
    private double lastTargetVy;

    // Sektirme sayacı ve faz durumu
    private Phase phase = Phase.TRACKING;
    private int bounceCount = 0;
    private int waitTicksRemaining = 0;
    private int postActivateTicks = 0;
    private int useCooldown = 0;
    private boolean itemUsedThisCycle = false;

    // Başlangıç orta noktası (ilk açılışta tek sefer kaydedilir)
    private boolean hasAnchor = false;
    private double anchorX;
    private double anchorY;
    private double anchorZ;
    private float anchorYaw;

    // İnsan simülasyonu: ara sıra etrafa göz atma
    private int glanceTicksRemaining = 0;
    private float glanceYawOffset = 0.0f;
    private float glancePitchOffset = 0.0f;
    private int glanceCooldown = 40;

    // Yalnızca modun bastığı tuşları bırakabilmek için: ileri, geri, sol, sağ
    private final boolean[] held = new boolean[4];

    public BeachBallTracker(Config config) {
        this.config = config;
    }

    public Phase getPhase() {
        return phase;
    }

    public int getBounceCount() {
        return bounceCount;
    }

    public void tick(Minecraft client) {
        if (client == null) {
            return;
        }
        LocalPlayer player = client.player;
        if (player == null || client.level == null) {
            reset(client);
            return;
        }

        if (useCooldown > 0) {
            useCooldown--;
        }

        // Ekran açıksa hareket ve takip tuşlarını bırak
        if (client.gui != null && client.gui.screen() != null) {
            releaseKeys(client);
            return;
        }

        // İlk açılışta orta noktayı tek sefer kaydet
        ensureAnchor(player);

        // Sektirme tespiti (TRACKING sırasında sayım yapılır)
        ArmorStand target = findTarget(client, player);
        if (target != null) {
            updateBounceCounter(target);
            if (phase == Phase.TRACKING && bounceCount >= targetBounces()) {
                phase = Phase.WAITING_AT_41;
                waitTicksRemaining = randomRange(waitMinTicks(), waitMaxTicks());
                lastTargetId = -1;
                lastTargetPos = null;
                releaseKeys(client);
                status(player, "41. sektirme! Takip bırakıldı, bekleniyor...");
                return;
            }
        }

        switch (phase) {
            case TRACKING -> tickTracking(client, player, target);
            case WAITING_AT_41 -> tickWaiting(client, player);
            case RETURNING_TO_CENTER -> tickReturningToCenter(client, player);
            case ACTIVATING_ITEM -> tickActivatingItem(client, player);
        }
    }

    private void tickTracking(Minecraft client, LocalPlayer player, ArmorStand target) {
        if (target == null) {
            releaseKeys(client);
            status(player, diagnose(client, player));
            return;
        }

        Vec3 pos = target.position();
        Vec3 velocity = Vec3.ZERO;
        if (target.getId() == lastTargetId && lastTargetPos != null) {
            velocity = pos.subtract(lastTargetPos);
            double limit = config != null ? config.teleportLimit : 4.0;
            if (velocity.lengthSqr() > limit * limit) {
                velocity = Vec3.ZERO;
            }
        }
        lastTargetId = target.getId();
        lastTargetPos = pos;

        // İnsan simülasyonu: zemine bakış + ara sıra etrafa göz atma
        applyHumanizedLook(player, pos);

        // Düşüyorsa oyuncunun hizasına inmesine kalan süreyi tahmin et
        double defaultPred = config != null ? config.defaultPrediction : 4.0;
        double maxPred = config != null ? config.maxPrediction : 12.0;
        double brakeTicks = config != null ? config.brakeTicks : 2.0;
        double deadzone = config != null ? config.deadzone : 0.25;

        double ticks = defaultPred;
        if (velocity.y < -0.01) {
            ticks = Mth.clamp((pos.y - player.getY()) / -velocity.y, 0.0, maxPred);
        }
        double predictedX = pos.x + velocity.x * ticks;
        double predictedZ = pos.z + velocity.z * ticks;

        Vec3 motion = player.getDeltaMovement();
        double dx = predictedX - (player.getX() + motion.x * brakeTicks);
        double dz = predictedZ - (player.getZ() + motion.z * brakeTicks);

        moveTowardDelta(client, player, dx, dz, deadzone);

        String movingText = (held[0] ? "ileri " : "") + (held[1] ? "geri " : "")
                + (held[2] ? "sol " : "") + (held[3] ? "sağ" : "");
        status(player, String.format("Sekme %d/%d | %.1f blok | %s",
                bounceCount, targetBounces(), Math.sqrt(target.distanceToSqr(player)),
                movingText.isEmpty() ? "hizalı" : movingText));
    }

    private void tickWaiting(Minecraft client, LocalPlayer player) {
        releaseKeys(client);
        clearGlance();
        waitTicksRemaining--;
        status(player, "Bekleniyor... (" + Math.max(0, waitTicksRemaining) + " tick)");
        if (waitTicksRemaining <= 0) {
            phase = Phase.RETURNING_TO_CENTER;
            itemUsedThisCycle = false;
        }
    }

    private void tickReturningToCenter(Minecraft client, LocalPlayer player) {
        if (!hasAnchor) {
            ensureAnchor(player);
        }

        double dx = anchorX - player.getX();
        double dz = anchorZ - player.getZ();
        double distSq = dx * dx + dz * dz;
        double tol = anchorTolerance();

        if (distSq <= tol * tol) {
            releaseKeys(client);
            smoothLookToward(player, anchorYaw, clampGroundPitch(48.0f), 8.0f);
            phase = Phase.ACTIVATING_ITEM;
            postActivateTicks = 3;
            itemUsedThisCycle = false;
            return;
        }

        // Merkeze dönerken hafifçe hedef yöne bak
        float desiredYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        smoothLookToward(player, desiredYaw, clampGroundPitch(42.0f), 7.0f);
        moveTowardDelta(client, player, dx, dz, tol * 0.6);
        status(player, String.format("Merkeze dönülüyor (%.1f blok)", Math.sqrt(distSq)));
    }

    private void tickActivatingItem(Minecraft client, LocalPlayer player) {
        releaseKeys(client);

        if (!itemUsedThisCycle && useCooldown == 0) {
            if (selectActivationItem(player)) {
                if (client.gameMode != null) {
                    client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
                    player.swing(InteractionHand.MAIN_HAND);
                }
                itemUsedThisCycle = true;
                useCooldown = 10;
                status(player, "Yeni eşya sağ tıkla aktifleştirildi.");
            } else {
                status(player, "Envanterde hedef eşya bulunamadı!");
                resetCycleToTracking();
                return;
            }
        }

        if (itemUsedThisCycle) {
            postActivateTicks--;
            if (postActivateTicks <= 0) {
                resetCycleToTracking();
            }
        }
    }

    private void ensureAnchor(LocalPlayer player) {
        if (!hasAnchor) {
            this.anchorX = player.getX();
            this.anchorY = player.getY();
            this.anchorZ = player.getZ();
            this.anchorYaw = player.getYRot();
            this.hasAnchor = true;
        }
    }

    private void updateBounceCounter(ArmorStand target) {
        if (target.getId() != lastTargetId || lastTargetPos == null) {
            lastTargetVy = 0.0;
            return;
        }
        double vy = target.getY() - lastTargetPos.y;
        // Düşüşten yukarı sıçramaya geçişi sektirme say
        if (lastTargetVy < -0.03 && vy > 0.03) {
            bounceCount++;
        }
        lastTargetVy = vy;
    }

    private void applyHumanizedLook(LocalPlayer player, Vec3 targetPos) {
        double dx = targetPos.x - player.getX();
        double dz = targetPos.z - player.getZ();
        float baseYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));

        // Zemine bakış bandı (armor stand takip ederken aşağı bakar)
        double dy = (targetPos.y + 0.5) - player.getEyeY();
        double horiz = Math.max(0.25, Math.sqrt(dx * dx + dz * dz));
        float rawPitch = (float) -Math.toDegrees(Math.atan2(dy, horiz));
        float groundPitch = clampGroundPitch(Math.max(rawPitch, 42.0f));

        // Ara sıra etrafa göz atma simülasyonu
        if (glanceTicksRemaining > 0) {
            glanceTicksRemaining--;
        } else {
            clearGlance();
            if (glanceCooldown > 0) {
                glanceCooldown--;
            } else if (ThreadLocalRandom.current().nextDouble() < glanceChance()) {
                glanceTicksRemaining = randomRange(4, 11);
                glanceYawOffset = (float) ThreadLocalRandom.current().nextDouble(-26.0, 26.0);
                glancePitchOffset = (float) ThreadLocalRandom.current().nextDouble(-10.0, 8.0);
                glanceCooldown = randomRange(45, 110);
            }
        }

        float targetYaw = Mth.wrapDegrees(baseYaw + glanceYawOffset);
        float targetPitch = clampGroundPitch(groundPitch + glancePitchOffset);
        smoothLookToward(player, targetYaw, targetPitch, maxTurnSpeed());
    }

    private void smoothLookToward(LocalPlayer player, float targetYaw, float targetPitch, float maxStep) {
        float currentYaw = player.getYRot();
        float currentPitch = player.getXRot();

        float yawDiff = Mth.wrapDegrees(targetYaw - currentYaw);
        float stepYaw = Mth.clamp(yawDiff, -maxStep, maxStep);
        float nextYaw = Mth.wrapDegrees(currentYaw + stepYaw);

        float pitchDiff = targetPitch - currentPitch;
        float stepPitch = Mth.clamp(pitchDiff, -maxStep * 0.7f, maxStep * 0.7f);
        float nextPitch = clampGroundPitch(currentPitch + stepPitch);

        player.setYRot(nextYaw);
        player.setXRot(nextPitch);
    }

    private float clampGroundPitch(float pitch) {
        return Mth.clamp(pitch, 35.0f, 75.0f);
    }

    private void clearGlance() {
        glanceYawOffset = 0.0f;
        glancePitchOffset = 0.0f;
    }

    private boolean selectActivationItem(LocalPlayer player) {
        Inventory inv = player.getInventory();
        String wantedId = activationItemId();

        // Önce hotbar'da ara (0..8)
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (!stack.isEmpty() && matchesItemId(stack, wantedId)) {
                inv.setSelectedSlot(slot);
                return true;
            }
        }
        return false;
    }

    private boolean matchesItemId(ItemStack stack, String wantedId) {
        if (wantedId == null || wantedId.isBlank()) {
            return !stack.is(Items.AIR);
        }
        String key = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return key.equals(wantedId);
    }

    private void moveTowardDelta(Minecraft client, LocalPlayer player, double dx, double dz, double deadzone) {
        double yaw = Math.toRadians(player.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        double forward = dx * -sin + dz * cos;
        double right = dx * -cos + dz * -sin;

        KeyMapping[] keys = movementKeys(client);
        setKey(keys, 0, forward > deadzone);
        setKey(keys, 1, forward < -deadzone);
        setKey(keys, 2, right < -deadzone);
        setKey(keys, 3, right > deadzone);
    }

    private void resetCycleToTracking() {
        phase = Phase.TRACKING;
        bounceCount = 0;
        waitTicksRemaining = 0;
        postActivateTicks = 0;
        itemUsedThisCycle = false;
        lastTargetId = -1;
        lastTargetPos = null;
        lastTargetVy = 0.0;
        clearGlance();
    }

    public void reset(Minecraft client) {
        resetCycleToTracking();
        if (client != null) {
            releaseKeys(client);
        }
    }

    public void resetAnchor() {
        hasAnchor = false;
    }

    private void releaseKeys(Minecraft client) {
        if (client == null || client.options == null) {
            return;
        }
        KeyMapping[] keys = movementKeys(client);
        for (int i = 0; i < keys.length; i++) {
            setKey(keys, i, false);
        }
    }

    private static KeyMapping[] movementKeys(Minecraft client) {
        return new KeyMapping[] {
                client.options.keyUp, client.options.keyDown,
                client.options.keyLeft, client.options.keyRight
        };
    }

    private void setKey(KeyMapping[] keys, int index, boolean down) {
        if (down) {
            keys[index].setDown(true);
            held[index] = true;
        } else if (held[index]) {
            keys[index].setDown(false);
            held[index] = false;
        }
    }

    private void status(LocalPlayer player, String message) {
        boolean show = config == null || config.showStatus;
        if (show && statusTimer++ % 10 == 0) {
            player.sendOverlayMessage(Component.literal(message));
        }
    }

    private List<ArmorStand> nearbyStands(Minecraft client, LocalPlayer player) {
        double r = config != null ? config.searchRadius : 8.0;
        double h = config != null ? config.searchHeight : 6.0;
        return client.level.getEntitiesOfClass(
                ArmorStand.class,
                player.getBoundingBox().inflate(r, h, r),
                stand -> {
                    double dx = stand.getX() - player.getX();
                    double dz = stand.getZ() - player.getZ();
                    return stand.isAlive() && dx * dx + dz * dz <= r * r;
                });
    }

    private String diagnose(Minecraft client, LocalPlayer player) {
        List<ArmorStand> stands = nearbyStands(client, player);
        if (stands.isEmpty()) return "Yakında ArmorStand yok";
        if (stands.stream().anyMatch(this::matches)) return "Hedef duruyor, hareket bekleniyor";
        long heads = stands.stream().filter(stand -> !headOf(stand).isEmpty()).count();
        return stands.size() + " ArmorStand var, " + heads + " tanesi oyuncu kafalı; filtreye uyan yok";
    }

    private ArmorStand findTarget(Minecraft client, LocalPlayer player) {
        List<ArmorStand> active = new ArrayList<>();
        for (ArmorStand stand : nearbyStands(client, player)) {
            if (!matches(stand)) continue;
            Vec3 previous = seen.put(stand.getId(), stand.position());
            int left = moving.getOrDefault(stand.getId(), 0) - 1;
            if (previous != null && previous.distanceToSqr(stand.position()) > 0.0004) left = 10;
            moving.put(stand.getId(), Math.max(left, 0));
            if (left > 0) active.add(stand);
        }
        return active.stream()
                .min(Comparator.comparingDouble(stand -> stand.distanceToSqr(player)))
                .orElse(null);
    }

    private static ItemStack headOf(ArmorStand stand) {
        ItemStack head = stand.getItemBySlot(EquipmentSlot.HEAD);
        if (!head.is(Items.PLAYER_HEAD)) head = stand.getMainHandItem();
        return head.is(Items.PLAYER_HEAD) ? head : ItemStack.EMPTY;
    }

    private boolean matches(ArmorStand stand) {
        ItemStack head = headOf(stand);
        boolean requireHead = config == null || config.requireHead;
        if (requireHead && head.isEmpty()) return false;

        String name = config != null ? config.nameFilter : "";
        if (name != null && !name.isEmpty()) {
            boolean standName = stand.getCustomName() != null
                    && stand.getCustomName().getString().contains(name);
            if (!standName && !head.getHoverName().getString().contains(name)) return false;
        }

        String tex = config != null ? config.textureFilter : "";
        return tex == null || tex.isEmpty() || hasTexture(head, tex);
    }

    private boolean hasTexture(ItemStack head, String textureFilter) {
        ResolvableProfile profile = head.get(DataComponents.PROFILE);
        if (profile == null) return false;

        for (Property property : profile.partialProfile().properties().get("textures")) {
            try {
                String json = new String(Base64.getDecoder().decode(property.value()), StandardCharsets.UTF_8);
                if (json.contains(textureFilter)) return true;
            } catch (IllegalArgumentException ignored) {
                // Bozuk Base64: eşleşme sayma.
            }
        }
        return false;
    }

    private int targetBounces() { return 41; }
    private int waitMinTicks() { return 12; }
    private int waitMaxTicks() { return 24; }
    private double anchorTolerance() { return 0.45; }
    private float maxTurnSpeed() { return 9.0f; }
    private double glanceChance() { return 0.06; }
    private String activationItemId() { return ""; }

    private static int randomRange(int min, int max) {
        if (max <= min) return min;
        return ThreadLocalRandom.current().nextInt(min, max + 1);
    }
}
