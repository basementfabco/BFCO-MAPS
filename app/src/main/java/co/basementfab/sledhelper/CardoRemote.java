package co.basementfab.sledhelper;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import java.util.ArrayList;
import java.util.List;

/**
 * Cardo remote: run the Cardo Connect app (groups, intercom, settings) without seeing or touching it.
 *
 * Cardo does not let other apps send commands to its headsets, so its own app has to do the talking.
 * Sled Helper opens Cardo Connect underneath and covers it with its own glove-size screen
 * (assets/cardo-remote.html). That screen lists what Cardo is showing right now, read through the
 * accessibility service, and each tap on it presses the matching thing in Cardo.
 * Done takes Cardo away and brings back whatever was open before (the map).
 *
 * Buttons the rider pins are kept here, so the map can show them and press them in one tap
 * (open, press, come back), with the cover screen up the whole time.
 */
final class CardoRemote {
    private final CardoAssist svc;
    private final Handler main;
    private final WindowManager wm;
    private WebView cover;                               // the cover screen, while open
    private WindowManager.LayoutParams coverLp;
    private final List<AccessibilityNodeInfo> nodes = new ArrayList<>();   // what the ids in the last screen() point at

    CardoRemote(CardoAssist svc, Handler main) {
        this.svc = svc;
        this.main = main;
        this.wm = (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE);
    }

    boolean isOpen() { return cover != null; }

    /**
     * Put the cover screen up and open Cardo Connect underneath it.
     * run: the labels to press in order and then come back (a pinned button), or null to let the rider look around.
     */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    void open(String runJson) {
        main.post(() -> {
            if (cover == null) {
                cover = new WebView(svc);
                cover.getSettings().setJavaScriptEnabled(true);
                cover.getSettings().setDomStorageEnabled(true);
                cover.addJavascriptInterface(new Bridge(), "Cardo");
                coverLp = new WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.OPAQUE);
                coverLp.gravity = Gravity.TOP | Gravity.START;
                wm.addView(cover, coverLp);
            }
            String q = runJson == null ? "" : "?run=" + android.net.Uri.encode(runJson);
            cover.loadUrl("file:///android_asset/cardo-remote.html" + q);
            Intent i = svc.getPackageManager().getLaunchIntentForPackage(Apps.cardoPackage(svc));
            if (i != null) {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { svc.startActivity(i); } catch (Exception ignored) { }
            }
        });
    }

    /** Take the cover away and leave Cardo Connect, back to whatever was open before. */
    void close() {
        main.post(() -> {
            if (cover != null) {
                try { wm.removeView(cover); } catch (Exception ignored) { }
                cover.destroy();
                cover = null;
            }
            synchronized (nodes) { nodes.clear(); }
            leaveCardo(0);
        });
    }

    // Press Back until Cardo Connect is no longer in front (its first screen then steps aside for the map).
    // If it will not let go, the Home button opens Sled Home.
    private void leaveCardo(int tries) {
        if (!cardoInFront()) return;
        if (tries >= 6) { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME); return; }
        svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
        main.postDelayed(() -> leaveCardo(tries + 1), 350);
    }

    private boolean cardoInFront() {
        AccessibilityNodeInfo root = svc.getRootInActiveWindow();
        return root != null && root.getPackageName() != null && root.getPackageName().toString().equals(Apps.cardoPackage(svc));
    }

    /** Cardo Connect's own window, under the cover. */
    private AccessibilityNodeInfo cardoRoot() {
        String pkg = Apps.cardoPackage(svc);
        try {
            for (AccessibilityWindowInfo w : svc.getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && pkg.equals(r.getPackageName().toString())) return r;
            }
        } catch (Exception ignored) { }
        return cardoInFront() ? svc.getRootInActiveWindow() : null;
    }

    // ---------- Reading Cardo's screen ----------

    private static String words(AccessibilityNodeInfo n) {
        CharSequence t = n.getText();
        if (t == null || t.length() == 0) t = n.getContentDescription();
        return t == null ? "" : t.toString().trim();
    }

    /** The words inside a button whose own label is empty (the words usually sit in its children). */
    private static String innerWords(AccessibilityNodeInfo n, int depth) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.getChildCount() && b.length() < 80; i++) {
            AccessibilityNodeInfo c = n.getChild(i);
            if (c == null || !c.isVisibleToUser()) continue;
            String w = words(c);
            if (w.length() == 0 && depth < 3) w = innerWords(c, depth + 1);
            if (w.length() > 0) { if (b.length() > 0) b.append(" · "); b.append(w); }
        }
        return b.toString();
    }

    private static boolean actionable(AccessibilityNodeInfo n) { return n.isClickable() || n.isCheckable() || n.isEditable(); }

    // Everything worth showing, in the order it is drawn: buttons (with the words inside them), switches, text boxes, plain words.
    private void walk(AccessibilityNodeInfo n, boolean insideButton, StringBuilder out) {
        if (n == null || !n.isVisibleToUser()) return;
        boolean act = actionable(n);
        String w = words(n);
        if (act) {
            if (w.length() == 0 && !n.isEditable()) w = innerWords(n, 0);
            add(n, n.isEditable() ? "field" : (n.isCheckable() ? "toggle" : "button"), w, out);
        } else if (n.isScrollable()) {
            add(n, "scroll", w, out);
        } else if (!insideButton && w.length() > 0) {
            add(n, "text", w, out);
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), insideButton || act, out);
    }

    private void add(AccessibilityNodeInfo n, String kind, String w, StringBuilder out) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.width() <= 0 || r.height() <= 0) return;
        int id = nodes.size();
        nodes.add(n);
        if (out.length() > 1) out.append(',');
        out.append("{\"id\":").append(id)
           .append(",\"k\":\"").append(kind).append('"')
           .append(",\"t\":\"").append(LocalServer.esc(w)).append('"')
           .append(",\"on\":").append(n.isChecked())
           .append(",\"x\":").append(r.left).append(",\"y\":").append(r.top)
           .append(",\"w\":").append(r.width()).append(",\"h\":").append(r.height()).append('}');
    }

    String screen() {
        synchronized (nodes) {
            nodes.clear();
            AccessibilityNodeInfo root = cardoRoot();
            if (root == null) return "{\"cardo\":false,\"items\":[]}";
            StringBuilder items = new StringBuilder("[");
            walk(root, false, items);
            items.append(']');
            return "{\"cardo\":true,\"items\":" + items + "}";
        }
    }

    private AccessibilityNodeInfo node(int id) {
        synchronized (nodes) { return id >= 0 && id < nodes.size() ? nodes.get(id) : null; }
    }

    // ---------- Doing things in Cardo ----------

    boolean press(int id) {
        AccessibilityNodeInfo n = node(id);
        if (n == null) return false;
        n.refresh();
        for (AccessibilityNodeInfo t = n; t != null; t = t.getParent()) {      // the words are often inside the thing you press
            if (t.isClickable() && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return tapAt(n);
    }

    // Some apps draw their buttons in a way that ignores a "click" request: tap the spot on the glass instead,
    // with the cover letting that one touch through to Cardo underneath.
    private boolean tapAt(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        if (r.width() <= 0) return false;
        main.post(() -> {
            setCover(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, true);
            Path p = new Path();
            p.moveTo(r.exactCenterX(), r.exactCenterY());
            GestureDescription g = new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build();
            AccessibilityService.GestureResultCallback back = new AccessibilityService.GestureResultCallback() {
                @Override public void onCompleted(GestureDescription d) { setCover(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, false); }
                @Override public void onCancelled(GestureDescription d) { setCover(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, false); }
            };
            if (!svc.dispatchGesture(g, back, main)) setCover(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, false);
        });
        return true;
    }

    boolean type(int id, String text) {
        AccessibilityNodeInfo n = node(id);
        if (n == null) return false;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    boolean scroll(int id, boolean down) {
        AccessibilityNodeInfo n = node(id);
        return n != null && n.performAction(down ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    // The cover takes no keyboard (so Back goes to Cardo) except while the rider is typing into one of its boxes.
    private void setCover(int flag, boolean on) {
        if (cover == null || coverLp == null) return;
        if (on) coverLp.flags |= flag; else coverLp.flags &= ~flag;
        try { wm.updateViewLayout(cover, coverLp); } catch (Exception ignored) { }
    }

    // ---------- Pinned buttons, shown on the map ----------

    private SharedPreferences prefs() { return svc.getSharedPreferences("cardo-remote", Context.MODE_PRIVATE); }
    static String pins(Context c) { return c.getSharedPreferences("cardo-remote", Context.MODE_PRIVATE).getString("pins", "[]"); }

    /** What the cover screen (assets/cardo-remote.html) can ask for. */
    final class Bridge {
        @JavascriptInterface public String screen() { return CardoRemote.this.screen(); }
        @JavascriptInterface public boolean press(int id) { return CardoRemote.this.press(id); }
        @JavascriptInterface public boolean type(int id, String text) { return CardoRemote.this.type(id, text); }
        @JavascriptInterface public boolean scroll(int id, boolean down) { return CardoRemote.this.scroll(id, down); }
        @JavascriptInterface public void back() { svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK); }
        @JavascriptInterface public void keyboard(boolean on) { main.post(() -> setCover(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, !on)); }
        @JavascriptInterface public String pins() { return prefs().getString("pins", "[]"); }
        @JavascriptInterface public void setPins(String json) { prefs().edit().putString("pins", json).apply(); }
        @JavascriptInterface public void done() { close(); }
    }
}
