package io.github.liuran001.mmliquidglass;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;

/** Low-rate gravity input for the optional glass highlight. */
final class GlassGravityController implements SensorEventListener {
    interface Listener { void onGravity(float x, float y, boolean available); }

    private final SensorManager sensors;
    private final Sensor gravity;
    private final Listener listener;
    private boolean enabled;
    private boolean registered;
    private float filteredX;
    private float filteredY;
    private long lastUpdate;

    GlassGravityController(Context context, Listener listener) {
        sensors = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        gravity = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_GRAVITY);
        this.listener = listener;
    }

    void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (enabled && gravity != null && sensors != null) {
            try {
                registered = sensors.registerListener(this, gravity, SensorManager.SENSOR_DELAY_UI);
            } catch (RuntimeException error) {
                registered = false;
                LiquidGlassModule.logErr("gravity sensor unavailable", error);
            }
            if (!registered) listener.onGravity(0f, 0f, false);
        } else {
            unregister();
            listener.onGravity(0f, 0f, false);
        }
    }

    void close() {
        enabled = false;
        unregister();
    }

    private void unregister() {
        if (registered && sensors != null) sensors.unregisterListener(this);
        registered = false;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!enabled || event.values.length < 2) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastUpdate < 50L) return;
        lastUpdate = now;
        // X/Y are acceleration in the display frame. Low-pass to avoid a
        // visibly nervous highlight while the device is held.
        float x = Math.max(-1f, Math.min(1f, event.values[0] / 9.81f));
        float y = Math.max(-1f, Math.min(1f, event.values[1] / 9.81f));
        filteredX += (x - filteredX) * 0.18f;
        filteredY += (y - filteredY) * 0.18f;
        try {
            listener.onGravity(filteredX, filteredY, true);
        } catch (RuntimeException error) {
            LiquidGlassModule.logErr("gravity highlight callback", error);
            setEnabled(false);
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
