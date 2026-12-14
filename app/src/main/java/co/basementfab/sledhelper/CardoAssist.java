package co.basementfab.sledhelper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

/**
 * Sled Helper's window into the Cardo Connect app. Android calls this kind of helper an accessibility service.
 * It presses one named button inside Cardo Connect when Sled Home asks for it (for example "Quick Access"),
 * and runs the Cardo remote (see CardoRemote): Cardo Connect under Sled Helper's own glove-size screen.
 * It only reads and presses things in Cardo Connect, and only when asked.
 */
public class CardoAssist extends AccessibilityService {
    static volatile CardoAssist live;
    private static volatile String wantLabel;
    private static volatile long wantUntil;
    static volatile String lastResult = "";
    volatile CardoRemote remote;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable retry = new Runnable() {
        @Override public void run() {
            if (wantLabel == null) return;
            if (SystemClock.elapsedRealtime() > wantUntil) { lastResult = "could not find \"" + wantLabel + "\" in Cardo Connect"; wantLabel = null; return; }
            if (!tryTap()) main.postDelayed(this, 350);
        }
    };

    /** Ask for a button with this name to be pressed as soon as it shows up, within the next few seconds. */
    static boolean request(String label, long forMs) {
        CardoAssist me = live;
        if (me == null) return false;
        wantLabel = label;
        wantUntil = SystemClock.elapsedRealtime() + forMs;
        lastResult = "looking for \"" + label + "\"";
        me.main.removeCallbacks(me.retry);
        me.main.postDelayed(me.retry, 300);
        return true;
    }

    @Override
    protected void onServiceConnected() {
        live = this;
        remote = new CardoRemote(this, main);
        try {                                   // follow Cardo Connect even if its internal name differs on this screen
            AccessibilityServiceInfo info = getServiceInfo();
            if (info != null) { info.packageNames = new String[] { Apps.cardoPackage(this) }; setServiceInfo(info); }
        } catch (Exception ignored) { }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (wantLabel != null && SystemClock.elapsedRealtime() <= wantUntil) tryTap();
    }

    private boolean tryTap() {
        String label = wantLabel;
        if (label == null) return true;
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) return false;
            List<AccessibilityNodeInfo> hits = root.findAccessibilityNodeInfosByText(label);
            if (hits == null) return false;
            for (AccessibilityNodeInfo n : hits) {
                AccessibilityNodeInfo t = n;
                for (int up = 0; up < 6 && t != null; up++) {        // the words are usually inside the thing you press
                    if (t.isClickable() && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        lastResult = "pressed \"" + label + "\"";
                        wantLabel = null;
                        return true;
                    }
                    t = t.getParent();
                }
            }
        } catch (Exception ignored) { }
        return false;
    }

    @Override public void onInterrupt() { }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        live = null;
        if (remote != null && remote.isOpen()) remote.close();
        return super.onUnbind(intent);
    }
}
