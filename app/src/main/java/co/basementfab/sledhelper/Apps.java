package co.basementfab.sledhelper;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Things both the home screen and the background helper need to know about the other apps on this screen. */
final class Apps {
    private Apps() { }

    /** Every app that has an icon you could tap: { package, name }, sorted by name. */
    static List<String[]> launchable(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        List<String[]> out = new ArrayList<>();
        List<String> seen = new ArrayList<>();
        try {
            for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (seen.contains(pkg)) continue;
                seen.add(pkg);
                out.add(new String[] { pkg, String.valueOf(ri.loadLabel(pm)) });
            }
        } catch (Exception ignored) { }
        Collections.sort(out, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) { return a[1].compareToIgnoreCase(b[1]); }
        });
        return out;
    }

    /** The Cardo Connect app on this screen: found by its name, in case its internal name differs. */
    static String cardoPackage(Context ctx) {
        try {
            if (ctx.getPackageManager().getLaunchIntentForPackage("com.cardo.smartset") != null) return "com.cardo.smartset";
            for (String[] a : launchable(ctx)) if (a[1].toLowerCase().contains("cardo")) return a[0];
        } catch (Exception ignored) { }
        return "com.cardo.smartset";
    }

    /** The home screen that came with this device (not Sled Helper), or null if there is no other. */
    static Intent stockHome(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_HOME);
        ResolveInfo best = null;
        try {
            for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
                if (ri.activityInfo == null || ri.activityInfo.packageName.equals(ctx.getPackageName())) continue;
                if (ri.activityInfo.packageName.equals("com.android.settings")) continue;      // Android's "pick a home app" stub
                boolean builtIn = ri.activityInfo.applicationInfo != null && (ri.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if (best == null || builtIn) best = ri;
            }
        } catch (Exception ignored) { }
        if (best == null) return null;
        Intent go = new Intent(Intent.ACTION_MAIN);
        go.addCategory(Intent.CATEGORY_HOME);
        go.setComponent(new ComponentName(best.activityInfo.packageName, best.activityInfo.name));
        go.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return go;
    }

    /** An app's icon as a small PNG picture. */
    static byte[] iconPng(Context ctx, String pkg) {
        try {
            Drawable d = ctx.getPackageManager().getApplicationIcon(pkg);
            Bitmap b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, 144, 144);
            d.draw(c);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            return out.toByteArray();
        } catch (Exception e) {
            return null;
        }
    }

    static String json(Context ctx) {
        StringBuilder j = new StringBuilder("{\"ok\":true,\"apps\":[");
        boolean first = true;
        for (String[] a : launchable(ctx)) {
            if (a[0].equals(ctx.getPackageName())) continue;
            if (!first) j.append(',');
            first = false;
            j.append("{\"pkg\":\"").append(LocalServer.esc(a[0])).append("\",\"name\":\"").append(LocalServer.esc(a[1])).append("\"}");
        }
        return j.append("]}").toString();
    }
}
