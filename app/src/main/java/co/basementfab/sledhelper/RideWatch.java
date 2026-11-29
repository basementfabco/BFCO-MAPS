package co.basementfab.sledhelper;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.hardware.TriggerEvent;
import android.hardware.TriggerEventListener;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * Sleep when parked, wake when moving.
 *
 * While the screen is off, this listens to the tablet's "significant motion" sensor: a built-in, very low power
 * sensor that tells when the device starts travelling (it is what phones use to notice you started driving).
 * When the sled moves off, the screen is switched on and the map is shown again. Nothing runs the GPS while parked.
 *
 * Screens without that sensor fall back to the movement sensor, read slowly and in batches, and wake on a sustained shake
 * rather than a single bump.
 *
 * Going to sleep is asked for by the map app (it knows you are parked and nobody is touching it). If the Sled Helper
 * accessibility switch is on, the screen is switched off straight away; otherwise Android's own screen timeout does it.
 */
final class RideWatch {
    private static final String TAG = "sled:wake";
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SensorManager sm;
    private final Sensor sig, accel;
    private boolean registered, armed;
    private long armedAt, lastWake;
    static volatile String lastEvent = "";

    RideWatch(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        sm = (SensorManager) this.ctx.getSystemService(Context.SENSOR_SERVICE);
        sig = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_SIGNIFICANT_MOTION);
        accel = sm == null ? null : sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
    }

    boolean hasMotionSensor() { return sig != null; }
    boolean enabled() { return ctx.getSharedPreferences(NowPlayingService.PREFS, Context.MODE_PRIVATE).getBoolean("wakeOnMove", false); }
    void setEnabled(boolean on) {
        ctx.getSharedPreferences(NowPlayingService.PREFS, Context.MODE_PRIVATE).edit().putBoolean("wakeOnMove", on).apply();
        if (!on) disarm();
        else if (!screenOn()) arm();
    }

    // ---------- follow the screen going off and on ----------
    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) { if (enabled()) arm(); }
            else if (Intent.ACTION_SCREEN_ON.equals(i.getAction())) disarm();
        }
    };

    void start() {
        if (registered) return;
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        try {
            if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED);
            else ctx.registerReceiver(screen, f);
            registered = true;
        } catch (Exception ignored) { }
        if (enabled() && !screenOn()) arm();
    }

    void stop() {
        disarm();
        if (registered) { try { ctx.unregisterReceiver(screen); } catch (Exception ignored) { } registered = false; }
    }

    private boolean screenOn() {
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isInteractive();
    }

    // ---------- watching for movement while the screen is off ----------
    private final TriggerEventListener onMove = new TriggerEventListener() {
        @Override public void onTrigger(TriggerEvent e) {      // fires once; it must be asked for again after each time
            armed = false;
            if (SystemClock.elapsedRealtime() - armedAt < 20000) { main.postDelayed(rearm, 30000); return; }     // just set down: ignore the jolt
            wake("moving");
        }
    };
    private final Runnable rearm = new Runnable() { @Override public void run() { if (enabled() && !screenOn()) arm(); } };

    // fallback: the movement sensor, read in batches (the tablet can sleep between them)
    private int shakes;
    private float baseline = -1;
    private final SensorEventListener onShake = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            float g = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            if (baseline < 0) baseline = g;
            baseline = baseline * 0.98f + g * 0.02f;
            if (Math.abs(g - baseline) > 1.6f) shakes++; else if (shakes > 0) shakes--;
            if (shakes > 40 && SystemClock.elapsedRealtime() - armedAt > 20000) { shakes = 0; wake("shaking"); }      // a few seconds of steady jolting, not one knock
        }
        @Override public void onAccuracyChanged(Sensor s, int a) { }
    };

    void arm() {
        if (armed) return;
        armed = true; armedAt = SystemClock.elapsedRealtime(); shakes = 0; baseline = -1;
        try {
            if (sig != null) sm.requestTriggerSensor(onMove, sig);
            else if (accel != null) sm.registerListener(onShake, accel, SensorManager.SENSOR_DELAY_NORMAL, 10_000_000);      // batched every 10 s
            lastEvent = "watching for movement";
        } catch (Exception e) { armed = false; lastEvent = "could not watch for movement: " + e.getMessage(); }
    }

    void disarm() {
        main.removeCallbacks(rearm);
        if (!armed) return;
        armed = false;
        try { if (sig != null) sm.cancelTriggerSensor(onMove, sig); } catch (Exception ignored) { }
        try { if (accel != null) sm.unregisterListener(onShake); } catch (Exception ignored) { }
    }

    // ---------- switching the screen on ----------
    @SuppressWarnings("deprecation")
    void wake(String why) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastWake < 5000) return;
        lastWake = now;
        lastEvent = "woke the screen (" + why + ")";
        disarm();
        try {                                  // turns the screen on even where an app may not open a window from the background
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE, TAG);
            wl.acquire(4000);
        } catch (Exception ignored) { }
        try {                                  // and shows it over the lock screen, back to the map that was open
            Intent i = new Intent(ctx, WakeActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            ctx.startActivity(i);
        } catch (Exception ignored) { }
    }

    // ---------- switching the screen off ----------
    /** Returns how it will happen: "off" now (accessibility switch on), or "timeout" (Android's own screen timeout). */
    String sleepNow() {
        CardoAssist a = CardoAssist.live;
        if (a != null && Build.VERSION.SDK_INT >= 28) {
            try { if (a.performGlobalAction(8 /* GLOBAL_ACTION_LOCK_SCREEN */)) { lastEvent = "switched the screen off"; return "off"; } } catch (Exception ignored) { }
        }
        lastEvent = "left the screen to its own timeout";
        return "timeout";
    }
}
