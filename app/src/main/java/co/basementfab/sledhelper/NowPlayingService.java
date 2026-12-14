package co.basementfab.sledhelper;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.view.KeyEvent;

import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Map;

/**
 * Runs quietly in the background once "notification access" is switched on for Sled Helper.
 * That access is how Android lets an app see what the music apps are playing and press their buttons.
 * It does not read or keep any notifications.
 */
public class NowPlayingService extends NotificationListenerService implements LocalServer.Api {
    public static final String VERSION = "2.1";
    public static final String PREFS = "sled";
    public static final String DEFAULT_ORIGIN = "https://bfcomaps.com";
    static volatile NowPlayingService live;

    private LocalServer server;
    RideWatch rideWatch;

    @Override
    public void onListenerConnected() {
        live = this;
        if (server == null) server = new LocalServer(this);
        server.start();
        if (rideWatch == null) rideWatch = new RideWatch(this);
        rideWatch.start();
    }

    @Override
    public void onListenerDisconnected() {
        live = null;
        if (server != null) server.stop();
        if (rideWatch != null) rideWatch.stop();
    }

    @Override
    public void onDestroy() {
        live = null;
        if (server != null) server.stop();
        if (rideWatch != null) rideWatch.stop();
        stopGps();
        super.onDestroy();
    }

    @Override
    public String allowedOrigin() {
        return getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("origin", DEFAULT_ORIGIN);
    }

    // ---------- This screen's own GPS, handed to Sled Home on request ----------
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Location lastFix;
    private volatile long lastAsked;
    private volatile boolean gpsRunning;
    private final LocationListener gpsListener = new LocationListener() {
        @Override public void onLocationChanged(Location l) { if (l != null) lastFix = l; }
        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) { }
    };
    private final Runnable gpsIdleCheck = new Runnable() {
        @Override public void run() {
            if (!gpsRunning) return;
            if (SystemClock.elapsedRealtime() - lastAsked > 60000) stopGps();     // nobody has asked for a minute: rest the GPS
            else main.postDelayed(this, 15000);
        }
    };

    boolean hasPermission(String name) { return checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED; }

    private void startGps() {
        if (gpsRunning) return;
        gpsRunning = true;
        main.post(new Runnable() {
            @Override public void run() {
                LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
                for (String provider : new String[] { LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER }) {
                    try {
                        Location known = lm.getLastKnownLocation(provider);
                        if (known != null && lastFix == null) lastFix = known;
                        lm.requestLocationUpdates(provider, 1000L, 0f, gpsListener, Looper.getMainLooper());
                    } catch (Exception ignored) { }      // that source is missing or not allowed on this screen
                }
                main.postDelayed(gpsIdleCheck, 15000);
            }
        });
    }

    private void stopGps() {
        gpsRunning = false;
        try { ((LocationManager) getSystemService(Context.LOCATION_SERVICE)).removeUpdates(gpsListener); } catch (Exception ignored) { }
    }

    String gpsJson() {
        if (!hasPermission("android.permission.ACCESS_FINE_LOCATION") && !hasPermission("android.permission.ACCESS_COARSE_LOCATION"))
            return "{\"ok\":false,\"why\":\"permission\"}";
        boolean always = hasPermission("android.permission.ACCESS_BACKGROUND_LOCATION");
        lastAsked = SystemClock.elapsedRealtime();
        startGps();
        Location l = lastFix;
        if (l == null) return "{\"ok\":false,\"why\":\"" + (always ? "waiting" : "background") + "\"}";
        long age = Math.max(0, (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1000000L);
        return "{\"ok\":true,\"lat\":" + l.getLatitude() + ",\"lon\":" + l.getLongitude()
                + ",\"acc\":" + (l.hasAccuracy() ? Math.round(l.getAccuracy()) : -1)
                + ",\"age\":" + age + ",\"always\":" + always + "}";
    }

    // ---------- Cameras: only a list, to learn whether this screen shares its cameras with other apps ----------
    String camerasJson() {
        StringBuilder j = new StringBuilder("{\"ok\":true,\"cameras\":[");
        try {
            CameraManager cm = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            boolean first = true;
            for (String id : cm.getCameraIdList()) {
                String facing = "unknown";
                try {
                    Integer f = cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING);
                    if (f != null) facing = f == 0 ? "front" : (f == 1 ? "back" : "external");
                } catch (Exception ignored) { }
                if (!first) j.append(',');
                first = false;
                j.append("{\"id\":\"").append(LocalServer.esc(id)).append("\",\"facing\":\"").append(facing).append("\"}");
            }
        } catch (Exception e) {
            return "{\"ok\":false,\"why\":\"" + LocalServer.esc(String.valueOf(e.getMessage())) + "\"}";
        }
        return j.append("]}").toString();
    }

    // ---------- Headset and volume ----------
    String audioJson() {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        String headset = "";
        try {
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                if (t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == 26 /* Bluetooth LE headset */) {
                    CharSequence n = d.getProductName();
                    headset = n == null || n.length() == 0 ? "Bluetooth headset" : n.toString();
                    break;
                }
            }
        } catch (Exception ignored) { }
        int vol = am.getStreamVolume(AudioManager.STREAM_MUSIC), max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        boolean muted = false;
        try { muted = am.isStreamMute(AudioManager.STREAM_MUSIC); } catch (Exception ignored) { }
        boolean fixed = false;           // some screens lock the volume so apps cannot change it
        try { fixed = am.isVolumeFixed(); } catch (Exception ignored) { }
        return "{\"ok\":true,\"headset\":\"" + LocalServer.esc(headset) + "\",\"vol\":" + vol + ",\"max\":" + max + ",\"muted\":" + muted + ",\"fixed\":" + fixed + "}";
    }

    /** The music app to talk to: whichever is playing, otherwise the most recent one. */
    MediaController pick() {
        try {
            MediaSessionManager m = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);
            List<MediaController> all = m.getActiveSessions(new ComponentName(this, NowPlayingService.class));
            if (all == null || all.isEmpty()) return null;
            for (MediaController c : all) {
                PlaybackState st = c.getPlaybackState();
                if (st != null && st.getState() == PlaybackState.STATE_PLAYING) return c;
            }
            return all.get(0);
        } catch (Exception e) {
            return null;
        }
    }

    private boolean installed(String pkg) {
        try { return getPackageManager().getLaunchIntentForPackage(pkg) != null; } catch (Exception e) { return false; }
    }

    private String appName(String pkg) {
        try { return String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0))); }
        catch (Exception e) { return pkg; }
    }

    private static String text(MediaMetadata md, String key) {
        if (md == null) return "";
        CharSequence v = md.getText(key);
        return v == null ? "" : v.toString();
    }

    private static Bitmap art(MediaMetadata md) {
        if (md == null) return null;
        Bitmap b = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        if (b == null) b = md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
        return b;
    }

    String nowJson() {
        StringBuilder j = new StringBuilder();
        j.append("{\"ok\":true,\"v\":\"").append(VERSION).append("\"");
        if (rideWatch != null) j.append(",\"wake\":{\"on\":").append(rideWatch.enabled()).append(",\"sensor\":").append(rideWatch.hasMotionSensor()).append(",\"off\":").append(CardoAssist.live != null).append("}");
        j.append(",\"spotify\":").append(installed("com.spotify.music"));
        j.append(",\"ytmusic\":").append(installed("com.google.android.apps.youtube.music"));
        MediaController c = pick();
        if (c == null) {
            j.append(",\"active\":false}");
            return j.toString();
        }
        MediaMetadata md = c.getMetadata();
        PlaybackState st = c.getPlaybackState();
        boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
        long pos = st == null ? 0 : st.getPosition();
        if (playing && st.getLastPositionUpdateTime() > 0) {
            pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
        }
        long dur = md == null ? 0 : md.getLong(MediaMetadata.METADATA_KEY_DURATION);
        String title = text(md, MediaMetadata.METADATA_KEY_TITLE);
        if (title.length() == 0) title = text(md, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        String artist = text(md, MediaMetadata.METADATA_KEY_ARTIST);
        if (artist.length() == 0) artist = text(md, MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        String album = text(md, MediaMetadata.METADATA_KEY_ALBUM);
        String pkg = c.getPackageName();
        j.append(",\"active\":true");
        j.append(",\"pkg\":\"").append(LocalServer.esc(pkg)).append("\"");
        j.append(",\"app\":\"").append(LocalServer.esc(appName(pkg))).append("\"");
        j.append(",\"title\":\"").append(LocalServer.esc(title)).append("\"");
        j.append(",\"artist\":\"").append(LocalServer.esc(artist)).append("\"");
        j.append(",\"album\":\"").append(LocalServer.esc(album)).append("\"");
        j.append(",\"playing\":").append(playing);
        j.append(",\"pos\":").append(Math.max(0, pos));
        j.append(",\"dur\":").append(Math.max(0, dur));
        j.append(",\"art\":\"").append(art(md) == null ? "" : Integer.toHexString((pkg + title + album).hashCode())).append("\"");
        j.append("}");
        return j.toString();
    }

    private void mediaKey(int code) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    @Override
    public LocalServer.Reply handle(String path, Map<String, String> q, boolean trusted) {
        if ("/now".equals(path) || "/ping".equals(path)) return LocalServer.Reply.json(nowJson());

        if ("/art".equals(path)) {
            MediaController c = pick();
            Bitmap b = c == null ? null : art(c.getMetadata());
            if (b == null) return LocalServer.Reply.error(404, "no picture");
            int max = Math.max(b.getWidth(), b.getHeight());
            if (max > 480) {
                float f = 480f / max;
                b = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * f)), Math.max(1, Math.round(b.getHeight() * f)), true);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 85, out);
            return new LocalServer.Reply(200, "image/jpeg", out.toByteArray());
        }

        if ("/icon".equals(path)) {
            byte[] png = q.get("pkg") == null ? null : Apps.iconPng(this, q.get("pkg"));
            if (png == null) return LocalServer.Reply.error(404, "no icon");
            return new LocalServer.Reply(200, "image/png", png);
        }

        // everything below changes something, so it must come from the Sled Home web address
        if (!trusted) return LocalServer.Reply.error(403, "this web address is not allowed to control Sled Helper");

        if ("/gps".equals(path)) return LocalServer.Reply.json(gpsJson());
        if ("/ridewatch".equals(path)) {          // the map app's Setup: sleep when parked, wake when moving
            if (rideWatch == null) return LocalServer.Reply.error(503, "not started");
            if (q.get("on") != null) rideWatch.setEnabled("1".equals(q.get("on")));
            return LocalServer.Reply.json("{\"ok\":true,\"on\":" + rideWatch.enabled() + ",\"sensor\":" + rideWatch.hasMotionSensor() + ",\"off\":" + (CardoAssist.live != null) + ",\"last\":\"" + LocalServer.esc(RideWatch.lastEvent) + "\"}");
        }
        if ("/sleep".equals(path)) {              // parked: switch the screen off now (or let it time out) and wake it when the sled moves
            if (rideWatch == null) return LocalServer.Reply.error(503, "not started");
            rideWatch.setEnabled(true);
            String how = rideWatch.sleepNow();
            return LocalServer.Reply.json("{\"ok\":true,\"how\":\"" + how + "\",\"sensor\":" + rideWatch.hasMotionSensor() + "}");
        }
        if ("/apps".equals(path)) return LocalServer.Reply.json(Apps.json(this));
        if ("/audio".equals(path)) return LocalServer.Reply.json(audioJson());
        if ("/cameras".equals(path)) return LocalServer.Reply.json(camerasJson());
        if ("/vol".equals(path)) {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            String what = q.get("do");
            int before = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            try {
                // flag 1 = also show Android's own volume bar, so you can see whether the screen accepted the change
                if ("up".equals(what)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 1);
                else if ("down".equals(what)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 1);
                else if ("mute".equals(what)) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 1);
                else return LocalServer.Reply.error(400, "unknown do");
            } catch (Exception e) { return LocalServer.Reply.error(500, "Android would not change the volume: " + e.getMessage()); }
            int after = am.getStreamVolume(AudioManager.STREAM_MUSIC), max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            boolean atEnd = ("up".equals(what) && before >= max) || ("down".equals(what) && before <= 0);
            if (!"mute".equals(what) && after == before && !atEnd) {
                String json = audioJson();
                return LocalServer.Reply.json(json.substring(0, json.length() - 1) + ",\"stuck\":true}");
            }
            return LocalServer.Reply.json(audioJson());
        }

        if ("/cmd".equals(path)) {
            String what = q.get("do");
            if (what == null) return LocalServer.Reply.error(400, "missing do");
            MediaController c = pick();
            if (c == null) {                       // nothing running yet: press the same button a headset would
                if ("play".equals(what) || "toggle".equals(what)) mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY);
                else if ("next".equals(what)) mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT);
                else if ("prev".equals(what)) mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS);
                return LocalServer.Reply.json("{\"ok\":true,\"sent\":\"key\"}");
            }
            MediaController.TransportControls t = c.getTransportControls();
            PlaybackState st = c.getPlaybackState();
            boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
            if ("toggle".equals(what)) { if (playing) t.pause(); else t.play(); }
            else if ("play".equals(what)) t.play();
            else if ("pause".equals(what)) t.pause();
            else if ("next".equals(what)) t.skipToNext();
            else if ("prev".equals(what)) t.skipToPrevious();
            else if ("seek".equals(what)) {
                try { t.seekTo(Long.parseLong(q.get("ms"))); } catch (Exception e) { return LocalServer.Reply.error(400, "bad ms"); }
            } else return LocalServer.Reply.error(400, "unknown do");
            return LocalServer.Reply.json("{\"ok\":true}");
        }

        if ("/cardopins".equals(path)) return LocalServer.Reply.json("{\"ok\":true,\"remote\":" + (CardoAssist.live != null) + ",\"pins\":" + CardoRemote.pins(this) + "}");
        if ("/cardo".equals(path) && q.get("remote") != null) {      // the Cardo remote: Cardo Connect under Sled Helper's own screen
            CardoAssist a = CardoAssist.live;
            if (a == null || a.remote == null) return LocalServer.Reply.error(409, "switch on Sled Helper's Cardo helper first (open Sled Helper, Step 5)");
            if (getPackageManager().getLaunchIntentForPackage(Apps.cardoPackage(this)) == null) return LocalServer.Reply.error(404, "Cardo Connect is not installed on this screen");
            String run = q.get("run");                                   // a pinned button: the labels to press, as a JSON list
            a.remote.open(run == null || run.length() == 0 ? null : run);
            return LocalServer.Reply.json("{\"ok\":true,\"remote\":true}");
        }
        if ("/cardo".equals(path)) {            // open Cardo Connect and press one of its buttons, e.g. Quick Access
            String tap = q.get("tap");
            Intent i = getPackageManager().getLaunchIntentForPackage(Apps.cardoPackage(this));
            if (i == null) return LocalServer.Reply.error(404, "Cardo Connect is not installed on this screen");
            boolean armed = tap != null && tap.length() > 0 && CardoAssist.request(tap, 9000);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); } catch (Exception e) { return LocalServer.Reply.error(500, "Android would not open Cardo Connect: " + e.getMessage()); }
            return LocalServer.Reply.json("{\"ok\":true,\"assist\":" + armed + "}");
        }

        if ("/open".equals(path)) {
            Intent i = null;
            String what = q.get("what");
            String pkg = q.get("pkg");
            if ("home".equals(what)) {             // the home screen the device came with, even when Sled Helper is the home app
                i = Apps.stockHome(this);
                if (i == null) { i = new Intent(Intent.ACTION_MAIN); i.addCategory(Intent.CATEGORY_HOME); }
            }
            else if ("homechooser".equals(what)) i = new Intent(Settings.ACTION_HOME_SETTINGS);
            else if ("menu".equals(what)) i = new Intent(this, HomeActivity.class);
            else if ("settings".equals(what)) i = new Intent(Settings.ACTION_SETTINGS);
            else if ("bluetooth".equals(what)) i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            else if (pkg != null) i = getPackageManager().getLaunchIntentForPackage("com.cardo.smartset".equals(pkg) ? Apps.cardoPackage(this) : pkg);
            if (i == null) return LocalServer.Reply.error(404, "that app is not installed on this screen");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try { startActivity(i); } catch (Exception e) { return LocalServer.Reply.error(500, "Android would not open it: " + e.getMessage()); }
            return LocalServer.Reply.json("{\"ok\":true}");
        }
        return null;
    }
}
