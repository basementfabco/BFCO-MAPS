package co.basementfab.sledhelper;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.ResolveInfo;
import android.os.Process;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Lets Sled Helper be chosen as this screen's home app. When it is, turning the screen on or pressing Home
 * opens Sled Home. This plain menu is the safety net: it appears if Sled Home cannot open, or if Home is
 * pressed twice quickly, and it can always hand the screen back to the home screen it came with.
 */
public class HomeActivity extends Activity {
    private static long lastAuto;         // when Sled Home was last opened automatically
    private TextView note;
    private LinearLayout appList;
    private Button autoBtn;

    private SharedPreferences prefs() { return getSharedPreferences(NowPlayingService.PREFS, Context.MODE_PRIVATE); }

    private TextView label(String text, float size, int colour) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(size);
        t.setTextColor(colour);
        t.setPadding(0, 16, 0, 6);
        return t;
    }

    private Button button(String text, View.OnClickListener what) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(20);
        b.setAllCaps(false);
        b.setMinHeight(120);
        b.setOnClickListener(what);
        return b;
    }

    private boolean openSledHome() {
        String origin = prefs().getString("origin", NowPlayingService.DEFAULT_ORIGIN);
        // 1. The installed Sled Home (added from Chrome's menu): opens full screen with no address bar.
        String pinPkg = prefs().getString("pinPkg", null), pinId = prefs().getString("pinId", null);
        if (pinPkg != null && pinId != null) {
            try {
                LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
                la.startShortcut(pinPkg, pinId, null, null, Process.myUserHandle());
                return true;
            } catch (Exception gone) { /* removed, or we are not the home app right now: fall through */ }
        }
        try {
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setData(Uri.parse(origin + "/"));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            // 2. Sled Home installed as a full app by Chrome: prefer it over a plain Chrome tab.
            try {
                for (ResolveInfo r : getPackageManager().queryIntentActivities(i, 0)) {
                    if (r.activityInfo != null && r.activityInfo.packageName != null && r.activityInfo.packageName.startsWith("org.chromium.webapk")) {
                        i.setPackage(r.activityInfo.packageName);
                        break;
                    }
                }
            } catch (Exception ignored) { }
            // 3. Otherwise a Chrome tab.
            startActivity(i);
            return true;
        } catch (Exception e) {
            note.setText("Sled Home could not be opened (" + e.getMessage() + "). Check that Chrome is installed, then tap Open Sled Home.");
            return false;
        }
    }

    private void safeStart(Intent i) {
        try { startActivity(i); } catch (Exception e) { note.setText("Android would not open that: " + e.getMessage()); }
    }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        final int snow = 0xFFEEF4F6, frost = 0xFF8FA9B3, blaze = 0xFFFF8A1F;
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(48, 36, 48, 48);
        col.setBackgroundColor(0xFF071318);

        col.addView(label("Sled Home", 34, snow));
        note = label("Press Home twice quickly to come back to this menu.", 17, frost);
        col.addView(note);
        col.addView(button("Open Sled Home", new View.OnClickListener() {
            @Override public void onClick(View v) { lastAuto = SystemClock.elapsedRealtime(); openSledHome(); }
        }));
        col.addView(button("The home screen this device came with", new View.OnClickListener() {
            @Override public void onClick(View v) {
                Intent i = Apps.stockHome(HomeActivity.this);
                if (i == null) note.setText("No other home screen was found on this device.");
                else safeStart(i);
            }
        }));
        col.addView(button("Android settings", new View.OnClickListener() {
            @Override public void onClick(View v) { safeStart(new Intent(Settings.ACTION_SETTINGS)); }
        }));
        col.addView(button("Choose which home screen this device uses", new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)); }
                catch (Exception e) { safeStart(new Intent(Settings.ACTION_SETTINGS)); }
            }
        }));
        autoBtn = button("", new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = prefs().getBoolean("auto", true);
                prefs().edit().putBoolean("auto", !on).apply();
                paintAuto();
            }
        });
        col.addView(autoBtn);
        col.addView(button("Sled Helper setup", new View.OnClickListener() {
            @Override public void onClick(View v) { safeStart(new Intent(HomeActivity.this, MainActivity.class)); }
        }));

        col.addView(label("All apps", 26, blaze));
        appList = new LinearLayout(this);
        appList.setOrientation(LinearLayout.VERTICAL);
        col.addView(appList);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF071318);
        scroll.addView(col);
        setContentView(scroll);
    }

    private void paintAuto() {
        autoBtn.setText(prefs().getBoolean("auto", true) ? "Opening Sled Home by itself: ON (tap to turn off)" : "Opening Sled Home by itself: OFF (tap to turn on)");
    }

    private void showApps() {
        appList.removeAllViews();
        for (final String[] a : Apps.launchable(this)) {
            if (a[0].equals(getPackageName())) continue;
            appList.addView(button(a[1], new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Intent i = getPackageManager().getLaunchIntentForPackage(a[0]);
                    if (i == null) note.setText(a[1] + " could not be opened.");
                    else safeStart(i);
                }
            }));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        paintAuto();
        showApps();
        long now = SystemClock.elapsedRealtime();
        // Open Sled Home by itself, unless we did that a moment ago (that is the "press Home twice" way to reach this menu).
        if (prefs().getBoolean("auto", true) && (lastAuto == 0 || now - lastAuto > 4000)) {
            lastAuto = now;
            openSledHome();
        }
    }

    @Override
    public void onBackPressed() { /* this is the home screen: there is nothing behind it to go back to */ }
}
