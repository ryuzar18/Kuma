package com.ishar.kuma;

/** Pure state machine for serialized, cumulative exact seeks. */
public final class ExactSeekCoordinator {
    public static final class SeekRequest {
        public final long generation;
        public final long positionMs;
        private SeekRequest(long generation, long positionMs) {
            this.generation = generation;
            this.positionMs = positionMs;
        }
    }

    private long generation;
    private long desiredPosition;
    private long inFlightPosition;
    private boolean hasDesired;
    private boolean inFlight;

    public long generation() { return generation; }
    public boolean hasPending() { return hasDesired || inFlight; }
    public long desiredPosition() { return desiredPosition; }

    public SeekRequest requestOffset(long currentPositionMs, long durationMs, long offsetMs) {
        long base = (hasDesired || inFlight) ? desiredPosition : currentPositionMs;
        long sum;
        try { sum = Math.addExact(base, offsetMs); } catch (ArithmeticException e) { sum = offsetMs > 0 ? Long.MAX_VALUE : Long.MIN_VALUE; }
        return requestPosition(sum, durationMs);
    }

    public SeekRequest requestPosition(long positionMs, long durationMs) {
        desiredPosition = clamp(positionMs, durationMs);
        hasDesired = true;
        if (inFlight) return null;
        return startNext();
    }

    /** Mark a dispatched request complete and return the next coalesced request, if any. */
    public SeekRequest complete(long requestGeneration) {
        if (!inFlight || requestGeneration != generation) return null;
        inFlight = false;
        hasDesired = desiredPosition != inFlightPosition;
        return hasDesired ? startNext() : null;
    }

    /** Invalidate all work, including requests from a previous video or lifecycle instance. */
    public void cancel() {
        generation++;
        hasDesired = false;
        inFlight = false;
        desiredPosition = 0;
        inFlightPosition = 0;
    }

    private SeekRequest startNext() {
        generation++;
        inFlight = true;
        hasDesired = false;
        inFlightPosition = desiredPosition;
        return new SeekRequest(generation, inFlightPosition);
    }

    private static long clamp(long positionMs, long durationMs) {
        long nonNegative = Math.max(0L, positionMs);
        return durationMs > 0 ? Math.min(durationMs, nonNegative) : nonNegative;
    }
}
