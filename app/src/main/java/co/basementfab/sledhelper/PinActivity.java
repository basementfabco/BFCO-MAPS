package co.basementfab.sledhelper;

import android.app.Activity;
import android.content.Context;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.os.Bundle;
import android.os.Process;

/**
 * Chrome only offers "Add to Home screen" / "Install app" when the screen's home app says it can accept
 * the new icon. Sled Helper is the home app, so this accepts it. Sled Helper shows no icons; it remembers
 * the installed Sled Home and opens it full screen (no address bar) whenever Home is pressed.
 */
public class PinActivity extends Activity {
    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        try {
            LauncherApps la = (LauncherApps) getSystemService(Context.LAUNCHER_APPS_SERVICE);
            LauncherApps.PinItemRequest req = la.getPinItemRequest(getIntent());
            if (req != null && req.isValid() && req.getRequestType() == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) {
                ShortcutInfo s = req.getShortcutInfo();
                if (s != null && req.accept()) {
                    getSharedPreferences(NowPlayingService.PREFS, Context.MODE_PRIVATE).edit()
                            .putString("pinPkg", s.getPackage()).putString("pinId", s.getId()).apply();
                    try { la.startShortcut(s.getPackage(), s.getId(), null, null, Process.myUserHandle()); } catch (Exception ignored) { }
                }
            }
        } catch (Exception ignored) { }
        finish();
    }
}
