package com.example.beachball;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Comparator;

import com.mojang.authlib.properties.Property;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.phys.Vec3;

public class BeachBallTracker {
    private static final double SEARCH_RADIUS = 10.0;
    private static final double DEADZONE = 0.3;          // blok
    private static final double DEFAULT_PREDICTION = 3;  // tick (yükselirken/yatay)
    private static final double MAX_PREDICTION = 10;     // tick (düşerken)
    private static final double BRAKE_TICKS = 2.0;       // kayma telafisi
    private static final double TELEPORT_LIMIT = 3.0;    // blok/tick

    // Boş bırakılırsa filtre uygulanmaz.
    private static final String NAME_FILTER = "";     // özel ismin bir parçası
    private static final String TEXTURE_FILTER = "";  // skin URL'sindeki hash'in bir parçası

    private int lastTargetId = -1;
    private Vec3 lastTargetPos;

    // Yalnızca modun bastığı tuşları bırakabilmek için: ileri, geri, sol, sağ
    private final boolean[] held = new boolean[4];

    public void tick(Minecraft client) {
        LocalPlayer player = client.player;

        // Yalnızca tek oyunculu dünyada ve ekran kapalıyken çalışır.
        if (!client.hasSingleplayerServer() || client.gui.screen() != null) {
            reset(client);
            return;
        }

        ArmorStand target = findTarget(client, player);
        if (target == null) {
            reset(client);
            return;
        }

        Vec3 pos = target.position();
        Vec3 velocity = Vec3.ZERO;
        if (target.getId() == lastTargetId && lastTargetPos != null) {
            velocity = pos.subtract(lastTargetPos);
            if (velocity.lengthSqr() > TELEPORT_LIMIT * TELEPORT_LIMIT) velocity = Vec3.ZERO;
        }
        lastTargetId = target.getId();
        lastTargetPos = pos;

        // Düşüyorsa oyuncunun hizasına inmesine kalan süreyi tahmin et.
        double ticks = DEFAULT_PREDICTION;
        if (velocity.y < -0.01) {
            ticks = Mth.clamp((pos.y - player.getY()) / -velocity.y, 0.0, MAX_PREDICTION);
        }
        double predictedX = pos.x + velocity.x * ticks;
        double predictedZ = pos.z + velocity.z * ticks;

        Vec3 motion = player.getDeltaMovement();
        double dx = predictedX - (player.getX() + motion.x * BRAKE_TICKS);
        double dz = predictedZ - (player.getZ() + motion.z * BRAKE_TICKS);

        // yaw 0 = +Z. ileri = (-sin, cos), sağ = (-cos, -sin)
        double yaw = Math.toRadians(player.getYRot());
        double sin = Math.sin(yaw);
        double cos = Math.cos(yaw);
        double forward = dx * -sin + dz * cos;
        double right = dx * -cos + dz * -sin;

        KeyMapping[] keys = movementKeys(client);
        setKey(keys, 0, forward > DEADZONE);
        setKey(keys, 1, forward < -DEADZONE);
        setKey(keys, 2, right < -DEADZONE);
        setKey(keys, 3, right > DEADZONE);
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

    private ArmorStand findTarget(Minecraft client, LocalPlayer player) {
        return client.level.getEntitiesOfClass(
                        ArmorStand.class,
                        player.getBoundingBox().inflate(SEARCH_RADIUS),
                        stand -> stand.isAlive()
                                && stand.distanceToSqr(player) <= SEARCH_RADIUS * SEARCH_RADIUS
                                && matches(stand))
                .stream()
                .min(Comparator.comparingDouble(stand -> stand.distanceToSqr(player)))
                .orElse(null);
    }

    private static boolean matches(ArmorStand stand) {
        ItemStack head = stand.getItemBySlot(EquipmentSlot.HEAD);
        if (!head.is(Items.PLAYER_HEAD)) head = stand.getMainHandItem();
        if (!head.is(Items.PLAYER_HEAD)) return false;

        if (!NAME_FILTER.isEmpty()) {
            boolean standName = stand.getCustomName() != null
                    && stand.getCustomName().getString().contains(NAME_FILTER);
            if (!standName && !head.getHoverName().getString().contains(NAME_FILTER)) return false;
        }

        return TEXTURE_FILTER.isEmpty() || hasTexture(head);
    }

    private static boolean hasTexture(ItemStack head) {
        ResolvableProfile profile = head.get(DataComponents.PROFILE);
        if (profile == null) return false;

        for (Property property : profile.partialProfile().properties().get("textures")) {
            try {
                String json = new String(Base64.getDecoder().decode(property.value()), StandardCharsets.UTF_8);
                if (json.contains(TEXTURE_FILTER)) return true;
            } catch (IllegalArgumentException ignored) {
                // Bozuk Base64: eşleşme sayma.
            }
        }
        return false;
    }
}
