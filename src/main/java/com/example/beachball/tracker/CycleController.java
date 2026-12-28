package com.example.beachball.tracker;

public final class CycleController {

    public enum Phase {
        TRACKING,
        WAITING_AT_41,
        RETURNING_TO_CENTER,
        ACTIVATING_ITEM
    }

    private Phase phase = Phase.TRACKING;
    private int waitTicksRemaining = 0;
    private int postActivateTicks = 0;

    public Phase getPhase() {
        return phase;
    }

    public void resetToTracking() {
        this.phase = Phase.TRACKING;
        this.waitTicksRemaining = 0;
        this.postActivateTicks = 0;
    }

    public void onBounceCountChanged(int currentBounces, int targetBounces, int waitTicks) {
        if (phase == Phase.TRACKING && currentBounces >= targetBounces) {
            phase = Phase.WAITING_AT_41;
            waitTicksRemaining = Math.max(1, waitTicks);
        }
    }

    public Phase tick(boolean atAnchor, boolean itemActivated) {
        switch (phase) {
            case TRACKING -> {
                return Phase.TRACKING;
            }
            case WAITING_AT_41 -> {
                waitTicksRemaining--;
                if (waitTicksRemaining <= 0) {
                    phase = Phase.RETURNING_TO_CENTER;
                }
                return phase;
            }
            case RETURNING_TO_CENTER -> {
                if (atAnchor) {
                    phase = Phase.ACTIVATING_ITEM;
                    postActivateTicks = 4; // 0.2 saniye kisa bekleme
                }
                return phase;
            }
            case ACTIVATING_ITEM -> {
                if (itemActivated) {
                    postActivateTicks--;
                    if (postActivateTicks <= 0) {
                        phase = Phase.TRACKING;
                    }
                }
                return phase;
            }
        }
        return phase;
    }
}
