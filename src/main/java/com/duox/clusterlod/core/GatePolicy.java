package com.duox.clusterlod.core;

public final class GatePolicy {
    public static final int FULL = 0;
    public static final int LOD = 1;
    public static final int SKIP = 2;
    public static final int DISTANCE_BUCKETS = 7;

    private final double fullDistance;
    private final double skipDistance;
    private final double minScreenPixels;
    private final double fullDistanceSquared;
    private final double skipDistanceSquared;

    public GatePolicy(double fullDistance, double skipDistance, double minScreenPixels) {
        this.fullDistance = Math.max(1.0D, fullDistance);
        this.skipDistance = Math.max(this.fullDistance, skipDistance);
        this.minScreenPixels = Math.max(0.0D, minScreenPixels);
        this.fullDistanceSquared = this.fullDistance * this.fullDistance;
        this.skipDistanceSquared = this.skipDistance * this.skipDistance;
    }

    public int evaluate(double distance, double radius, double projectionScale) {
        if (distance <= this.fullDistance) {
            return FULL;
        }
        if (distance > this.skipDistance) {
            return SKIP;
        }
        if (this.minScreenPixels > 0.0D && projectionScale > 0.0D) {
            double pixels = Math.max(0.0D, radius) * projectionScale / Math.max(distance, 1.0E-6D);
            if (pixels < this.minScreenPixels) {
                return SKIP;
            }
        }
        return LOD;
    }

    public int evaluateSquared(double distanceSquared, double radius, double projectionScale) {
        if (distanceSquared <= this.fullDistanceSquared) {
            return FULL;
        }
        if (distanceSquared > this.skipDistanceSquared) {
            return SKIP;
        }
        if (this.minScreenPixels > 0.0D && projectionScale > 0.0D) {
            double distance = Math.sqrt(distanceSquared);
            double pixels = Math.max(0.0D, radius) * projectionScale / Math.max(distance, 1.0E-6D);
            if (pixels < this.minScreenPixels) {
                return SKIP;
            }
        }
        return LOD;
    }

    public int applyBudget(int decision, int renderedThisFrame, int budget) {
        if (decision != SKIP && budget > 0 && renderedThisFrame >= budget) {
            return SKIP;
        }
        return decision;
    }

    public boolean usesScreenSize() {
        return this.minScreenPixels > 0.0D;
    }

    public static int distanceBucket(double distance) {
        if (distance < 16.0D) {
            return 0;
        }
        if (distance < 32.0D) {
            return 1;
        }
        if (distance < 64.0D) {
            return 2;
        }
        if (distance < 96.0D) {
            return 3;
        }
        if (distance < 128.0D) {
            return 4;
        }
        if (distance < 256.0D) {
            return 5;
        }
        return 6;
    }

    public static int distanceBucketSquared(double distanceSquared) {
        if (distanceSquared < 1024.0D) {
            return distanceSquared < 256.0D ? 0 : 1;
        }
        if (distanceSquared < 4096.0D) {
            return 2;
        }
        if (distanceSquared < 9216.0D) {
            return 3;
        }
        if (distanceSquared < 16384.0D) {
            return 4;
        }
        if (distanceSquared < 65536.0D) {
            return 5;
        }
        return 6;
    }

    public static double projectionScale(int viewportHeight, double verticalFovDegrees) {
        double halfFov = Math.toRadians(Math.max(1.0D, verticalFovDegrees)) * 0.5D;
        double tangent = Math.tan(halfFov);
        if (tangent <= 1.0E-6D) {
            return viewportHeight * 0.5D;
        }
        return viewportHeight * 0.5D / tangent;
    }

    public double fullDistance() {
        return this.fullDistance;
    }

    public double skipDistance() {
        return this.skipDistance;
    }

    public double minScreenPixels() {
        return this.minScreenPixels;
    }
}
