package co.basementfab.sledhelper;

import android.app.Activity;
import android.app.AppOpsManager;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import java.util.List;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The one screen of Sled Helper: shows whether it is switched on, and how to switch it on. */
public class MainActivity extends Activity {
    private TextView status;
    private TextView playing;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(); handler.postDelayed(this, 2000); }
    };

    private TextView label(String text, float size, int colour) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(colour);
        t.setPadding(0, 18, 0, 6);
        return t;
    }

    private Button button(String text, View.OnClickListener what) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(20);
        b.setAllCaps(false);
        b.setMinHeight(130);
        b.setOnClickListener(what);
        return b;
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        final int white = 0xFFF2F5F7, grey = 0xFFA9B4C0, orange = 0xFFFF9A2E;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(48, 36, 48, 48);
        col.setBackgroundColor(0xFF0B0F14);

        col.addView(label("Sled Helper " + NowPlayingService.VERSION, 30, orange));
        col.addView(label("Lets the Sled Home screen show and control the music playing in Spotify, YouTube Music or any other music app, and open apps for you. It works with no signal.", 18, grey));

        status = label("", 22, white);
        col.addView(status);
        col.addView(button("Step 1: Turn on access for Sled Helper", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            }
        }));
        col.addView(label("In the list that opens, switch on Sled Helper. Android calls this \"notification access\"; it is the only way an app is allowed to see what is playing. Sled Helper does not read or keep your notifications.", 16, grey));
        col.addView(label("If the switch is greyed out and says \"Restricted setting\": tap the button below, tap the three dots at the top right, choose \"Allow restricted settings\", then try Step 1 again.", 16, grey));
        col.addView(button("Open Sled Helper's app info", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                i.setData(Uri.parse("package:" + getPackageName()));
                try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            }
        }));

        col.addView(label("Step 2: Start some music, then come back here", 22, white));
        playing = label("", 18, grey);
        col.addView(playing);

        col.addView(label("Web address allowed to use Sled Helper", 22, white));
        col.addView(label("Only change this if your Sled Home web address changes.", 16, grey));
        final EditText origin = new EditText(this);
        origin.setSingleLine(true);
        origin.setTextSize(18);
        origin.setTextColor(white);
        origin.setText(getSharedPreferences(NowPlayingService.PREFS, Context.MODE_PRIVATE).getString("origin", NowPlayingService.DEFAULT_ORIGIN));
        col.addView(origin);
        col.addView(button("Save web address", new View.OnClickListener() {
            @Override public void onClick(View v) {
                String text = origin.getText().toString().trim();
                while (text.endsWith("/")) text = text.substring(0, text.length() - 1);
                getSharedPreferences(NowPlayingService.PREFS, Context.MODE_PRIVATE).edit().putString("origin", text).apply();
                origin.setText(text);
                refresh();
            }
        }));

        // ----- Replace the screen's own home screen -----
        col.addView(label("Step 4 (optional): Start the screen in Sled Home", 22, white));
        col.addView(label("Makes Sled Home the home screen of this device, in place of the one it came with. Tap the button, choose Sled Home, and pick Always if asked. To go back, come here and choose the original one again.", 16, grey));
        col.addView(button("Choose this screen's home app", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            }
        }));

        // ----- Cardo without the Cardo app, and switching the screen off when parked -----
        col.addView(label("Step 5 (optional): Cardo groups and intercom from the map, and switching the screen off when parked", 22, white));
        col.addView(label("Lets the map run Cardo Connect for you: Cardo's buttons (groups, intercom and the rest) show on Sled Helper's own glove-size screen, and the ones you pin show on the map. Tap the button, find \"Sled Helper: Cardo and screen sleep\" in the list (it may be under Installed apps or Downloaded apps), and switch it on. It only works inside Cardo Connect.", 16, grey));
        assistStatus = label("", 18, grey);
        col.addView(assistStatus);
        col.addView(button("Open accessibility settings", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            }
        }));

        // ----- Sleep when parked, wake when moving -----
        col.addView(label("Step 6 (optional): Sleep when parked, wake when moving", 22, white));
        col.addView(label("Saves battery on a tablet. When you have been parked a while (set in the map's Setup, under Home), the screen goes to sleep. As soon as the sled moves off, Sled Helper switches it back on with the map showing. It uses the tablet's own low-power motion sensor, not the GPS, while parked. For the screen to switch off straight away, also switch on \"Sled Helper: Cardo button and screen sleep\" in accessibility settings (Step 5); without it the screen goes off at Android's own screen timeout. If the tablet has a PIN, the map shows over the lock screen; a tablet kept on the sled is simplest with no PIN.", 16, grey));
        wakeStatus = label("", 18, grey);
        col.addView(wakeStatus);

        // ----- This screen's GPS -----
        col.addView(label("Step 3: Share this screen's GPS with Sled Home", 22, white));
        col.addView(label("Used when your radio has no GPS of its own. The position stays on this screen; it only goes to the radio group the same way a radio's own GPS would.", 16, grey));
        gpsStatus = label("", 18, grey);
        col.addView(gpsStatus);
        col.addView(button("Allow location", new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean fine = checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == PackageManager.PERMISSION_GRANTED;
                if (!fine) requestPermissions(new String[] { "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION" }, 1);
                else requestPermissions(new String[] { "android.permission.ACCESS_BACKGROUND_LOCATION" }, 2);
            }
        }));
        col.addView(label("Tap it twice: the first time choose \"While using the app\" and \"Precise\". The second time Android opens a settings page; choose \"Allow all the time\" there. All the time is needed because the helper works behind Sled Home, not on screen.", 16, grey));

        // ----- Floating buttons drawn over the screen by other apps -----
        col.addView(label("Floating button in the way?", 22, white));
        col.addView(label("Android does not let one app remove another app's floating button. Below are the apps on this screen that are allowed to draw on top of everything. The one that looks like it belongs to the screen maker is the likely one. Tap it, then turn off \"Display over other apps\", or tap Force stop or Disable.", 16, grey));
        overlayList = new LinearLayout(this);
        overlayList.setOrientation(LinearLayout.VERTICAL);
        col.addView(overlayList);
        col.addView(button("Open the full \"Display over other apps\" list", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)); }
                catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            }
        }));

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF0B0F14);
        scroll.addView(col);
        setContentView(scroll);
    }

    private LinearLayout overlayList;
    private TextView gpsStatus;
    private TextView assistStatus;
    private TextView wakeStatus;

    /** Lists the apps that may draw over other apps, most likely culprits first. */
    private void showOverlayApps() {
        overlayList.removeAllViews();
        int shown = 0;
        try {
            PackageManager pm = getPackageManager();
            AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            List<PackageInfo> all = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS);
            for (int pass = 0; pass < 2; pass++) {          // pass 0: switched on;  pass 1: allowed to ask but unclear
                for (final PackageInfo pi : all) {
                    if (pi.requestedPermissions == null || pi.applicationInfo == null) continue;
                    if (pi.packageName.equals(getPackageName())) continue;
                    boolean asks = false;
                    for (String perm : pi.requestedPermissions) if ("android.permission.SYSTEM_ALERT_WINDOW".equals(perm)) asks = true;
                    if (!asks) continue;
                    boolean builtIn = (pi.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    int mode = AppOpsManager.MODE_DEFAULT;
                    try { mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, pi.applicationInfo.uid, pi.packageName); } catch (Exception ignored) { }
                    boolean on = mode == AppOpsManager.MODE_ALLOWED;
                    boolean off = mode == AppOpsManager.MODE_ERRORED || mode == AppOpsManager.MODE_IGNORED;
                    if (off) continue;
                    if ((pass == 0) != on) continue;
                    String name = String.valueOf(pm.getApplicationLabel(pi.applicationInfo));
                    String line = name + "\n" + pi.packageName + "\n" + (on ? "Switched ON" : "May be on") + (builtIn ? " - came with the screen" : " - installed later");
                    overlayList.addView(button(line, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                            i.setData(Uri.parse("package:" + pi.packageName));
                            try { startActivity(i); } catch (Exception e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                        }
                    }));
                    shown++;
                }
            }
        } catch (Exception e) {
            overlayList.addView(label("Could not read the list of apps: " + e.getMessage(), 16, 0xFFFF8E7A));
        }
        if (shown == 0) overlayList.addView(label("No apps found with that permission. The floating button is probably part of the screen's own system; look for \"Assistive Touch\" in the screen maker's Settings.", 16, 0xFFA9B4C0));
    }

    private boolean accessOn() {
        String on = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        return on != null && on.contains(getPackageName());
    }

    private void refresh() {
        boolean fine = checkSelfPermission("android.permission.ACCESS_FINE_LOCATION") == PackageManager.PERMISSION_GRANTED;
        boolean always = checkSelfPermission("android.permission.ACCESS_BACKGROUND_LOCATION") == PackageManager.PERMISSION_GRANTED;
        if (!fine) { gpsStatus.setText("GPS sharing: OFF. Tap Allow location."); gpsStatus.setTextColor(0xFFFF8E7A); }
        else if (!always) { gpsStatus.setText("GPS sharing: half done. Tap Allow location again and choose \"Allow all the time\"."); gpsStatus.setTextColor(0xFFFFC46B); }
        else { gpsStatus.setText("GPS sharing: ON."); gpsStatus.setTextColor(0xFF5BE49B); }
        if (CardoAssist.live != null) { assistStatus.setText("Cardo helper: ON." + (CardoAssist.lastResult.length() > 0 ? " Last time: " + CardoAssist.lastResult + "." : "")); assistStatus.setTextColor(0xFF5BE49B); }
        else { assistStatus.setText("Cardo helper: OFF."); assistStatus.setTextColor(0xFFA9B4C0); }
        boolean on = accessOn();
        NowPlayingService svc = NowPlayingService.live;
        if (svc == null || svc.rideWatch == null) { wakeStatus.setText("Sleep and wake: waiting for Step 1."); wakeStatus.setTextColor(0xFFA9B4C0); }
        else if (!svc.rideWatch.enabled()) { wakeStatus.setText("Sleep and wake: OFF. Switch it on in the map: Setup, Home, Sleep when parked."); wakeStatus.setTextColor(0xFFA9B4C0); }
        else { wakeStatus.setText("Sleep and wake: ON" + (svc.rideWatch.hasMotionSensor() ? "" : " (this tablet has no motion sensor, so it uses the shake sensor)") + (CardoAssist.live != null ? ". Screen switches off straight away." : ". Screen goes off at Android's screen timeout.") + (RideWatch.lastEvent.length() > 0 ? " Last: " + RideWatch.lastEvent + "." : "")); wakeStatus.setTextColor(0xFF5BE49B); }
        if (!on) {
            status.setText("Status: OFF. Do Step 1.");
            status.setTextColor(0xFFFF8E7A);
            playing.setText("Waiting for access.");
        } else if (svc == null) {
            status.setText("Status: access is on, starting up... If this stays for more than a minute, switch the access off and on again, or restart the screen.");
            status.setTextColor(0xFFFFC46B);
            playing.setText("Waiting for the helper to start.");
        } else {
            status.setText("Status: ON and ready.");
            status.setTextColor(0xFF5BE49B);
            android.media.session.MediaController c = svc.pick();
            if (c == null) playing.setText("Nothing is playing yet.");
            else {
                android.media.MediaMetadata md = c.getMetadata();
                CharSequence title = md == null ? null : md.getText(android.media.MediaMetadata.METADATA_KEY_TITLE);
                playing.setText("I can see: " + (title == null ? "(no title)" : title) + "\nfrom " + c.getPackageName() + "\nThat means it is working. Go back to Sled Home and open Music.");
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        showOverlayApps();
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(tick);
        super.onPause();
    }
}
