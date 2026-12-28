package com.example.beachball.anchor;

public final class AnchorManager {
    private boolean hasAnchor = false;
    private double x;
    private double y;
    private double z;
    private float yaw;

    public void saveIfEmpty(double playerX, double playerY, double playerZ, float playerYaw) {
        if (!hasAnchor) {
            this.x = playerX;
            this.y = playerY;
            this.z = playerZ;
            this.yaw = playerYaw;
            this.hasAnchor = true;
        }
    }

    public void reset() {
        this.hasAnchor = false;
    }

    public boolean hasAnchor() {
        return hasAnchor;
    }

    public boolean isAtCenter(double playerX, double playerZ, double tolerance) {
        if (!hasAnchor) {
            return false;
        }
        double dx = playerX - x;
        double dz = playerZ - z;
        return Math.sqrt(dx * dx + dz * dz) <= tolerance;
    }

    public double getX() {
        return x;
    }

    public double getY() {
        return y;
    }

    public double getZ() {
        return z;
    }

    public float getYaw() {
        return yaw;
    }
}
