package com.example.beachball;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.mojang.authlib.properties.Property;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;

public class BeachBallTracker {
    private final Config config;
    private int statusTimer;
    private final Map<Integer, Vec3> seen = new HashMap<>();   // standların önceki konumu
    private final Map<Integer, Integer> moving = new HashMap<>(); // kalan "hareketli" tick

    public BeachBallTracker(Config config) {
        this.config = config;
    }

    private int lastTargetId = -1;
    private Vec3 lastTargetPos;

    // Yalnızca modun bastığı tuşları bırakabilmek için: ileri, geri, sol, sağ
    private final boolean[] held = new boolean[4];

    public void tick(Minecraft client) {
        LocalPlayer player = client.player;

        // Yalnızca tek oyunculu dünyada ve ekran kapalıyken çalışır.
        if (client.gui.screen() != null) {
            reset(client);
            return;
        }
        if (!client.hasSingleplayerServer()) {
            reset(client);
            status(player, "Yalnızca tek oyunculu dünyada çalışır");
            return;
        }

        ArmorStand target = findTarget(client, player);
        if (target == null) {
            reset(client);
            status(player, diagnose(client, player));
            return;
        }

        Vec3 pos = target.position();
        Vec3 velocity = Vec3.ZERO;
        if (target.getId() == lastTargetId && lastTargetPos != null) {
            velocity = pos.subtract(lastTargetPos);
            if (velocity.lengthSqr() > config.teleportLimit * config.teleportLimit) velocity = Vec3.ZERO;
        }
        lastTargetId = target.getId();
        lastTargetPos = pos;

        // Düşüyorsa oyuncunun hizasına inmesine kalan süreyi tahmin et.
        double ticks = config.defaultPrediction;
        if (velocity.y < -0.01) {
            ticks = Mth.clamp((pos.y - player.getY()) / -velocity.y, 0.0, config.maxPrediction);
        }
        double predictedX = pos.x + velocity.x * ticks;
        double predictedZ = pos.z + velocity.z * ticks;

        Vec3 motion = player.getDeltaMovement();
        double dx = predictedX - (player.getX() + motion.x * config.brakeTicks);
        double dz = predictedZ - (player.getZ() + motion.z * config.brakeTicks);

        // yaw 0 = +Z. ileri = (-sin, cos), sağ = (-cos, -sin)
        double yaw = Math.toRadians(player.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        double forward = dx * -sin + dz * cos;
        double right = dx * -cos + dz * -sin;

        KeyMapping[] keys = movementKeys(client);
        setKey(keys, 0, forward > config.deadzone);
        setKey(keys, 1, forward < -config.deadzone);
        setKey(keys, 2, right < -config.deadzone);
        setKey(keys, 3, right > config.deadzone);

        String moving = (held[0] ? "ileri " : "") + (held[1] ? "geri " : "")
                + (held[2] ? "sol " : "") + (held[3] ? "sağ" : "");
        status(player, String.format("Hedef %.1f blok | %s",
                Math.sqrt(target.distanceToSqr(player)), moving.isEmpty() ? "hizalı" : moving));
    }

    public void reset(Minecraft client) {
        lastTargetId = -1;
        lastTargetPos = null;
        releaseKeys(client);
    }

    private void releaseKeys(Minecraft client) {
        KeyMapping[] keys = movementKeys(client);
        for (int i = 0; i < keys.length; i++) setKey(keys, i, false);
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
        if (config.showStatus && statusTimer++ % 10 == 0) {
            player.sendOverlayMessage(Component.literal(message));
        }
    }

    private List<ArmorStand> nearbyStands(Minecraft client, LocalPlayer player) {
        double r = config.searchRadius;
        return client.level.getEntitiesOfClass(
                ArmorStand.class,
                player.getBoundingBox().inflate(r, config.searchHeight, r),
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

    // Yalnızca son 10 tick içinde hareket etmiş standlar hedef sayılır.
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
        if (config.requireHead && head.isEmpty()) return false;

        String name = config.nameFilter;
        if (!name.isEmpty()) {
            boolean standName = stand.getCustomName() != null
                    && stand.getCustomName().getString().contains(name);
            if (!standName && !head.getHoverName().getString().contains(name)) return false;
        }

        return config.textureFilter.isEmpty() || hasTexture(head);
    }

    private boolean hasTexture(ItemStack head) {
        ResolvableProfile profile = head.get(DataComponents.PROFILE);
        if (profile == null) return false;

        for (Property property : profile.partialProfile().properties().get("textures")) {
            try {
                String json = new String(Base64.getDecoder().decode(property.value()), StandardCharsets.UTF_8);
                if (json.contains(config.textureFilter)) return true;
            } catch (IllegalArgumentException ignored) {
                // Bozuk Base64: eşleşme sayma.
            }
        }
        return false;
    }
}
