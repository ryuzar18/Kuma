package com.ishar.kuma;

/** The picker must never replace the media item on cancellation or release its player onStop. */
public final class PickerState {
    public boolean pending;
    public long position;
    public boolean playWhenReady;
    public void begin(long position, boolean playWhenReady) {
        this.position = Math.max(0, position);
        this.playWhenReady = playWhenReady;
        pending = true;
    }
    public void finish() { pending = false; }
    public boolean retainPlayerOnStop() { return pending; }
}
