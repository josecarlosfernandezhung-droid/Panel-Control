package com.tototools.catalogo.plugins;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;

/**
 * Revisa cada ~30 min (aunque la pantalla esté bloqueada o la app cerrada) si el catálogo tiene productos nuevos,
 * ofertas, rebajas o productos que vuelven, y avisa con una notificación. No necesita servidor propio:
 * lee el mismo datos/lite.json que usa la app.
 */
public class NovedadesAlarma extends BroadcastReceiver {
    public static volatile boolean primerPlano = false;
    static final int ID_ALARMA = 7411, ID_NOTI = 7412;

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("novedades", Context.MODE_PRIVATE);
    }

    static void armar(Context ctx, boolean pronto) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            Intent it = new Intent(ctx, NovedadesAlarma.class);
            it.setAction("NOVEDADES_ALARMA");
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, ID_ALARMA, it, fl);
            long min = prefs(ctx).getInt("min", 30);
            long t = System.currentTimeMillis() + (pronto ? 60000L : min * 60000L);
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi);
            else am.set(AlarmManager.RTC_WAKEUP, t, pi);
        } catch (Throwable x) { }
    }

    static void cancelar(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            Intent it = new Intent(ctx, NovedadesAlarma.class);
            it.setAction("NOVEDADES_ALARMA");
            int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
            am.cancel(PendingIntent.getBroadcast(ctx, ID_ALARMA, it, fl));
        } catch (Throwable x) { }
    }

    @Override
    public void onReceive(final Context ctx, Intent in) {
        String ac = in == null ? null : in.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(ac) || "android.intent.action.MY_PACKAGE_REPLACED".equals(ac)) {
            if (prefs(ctx).getBoolean("on", false)) armar(ctx, true);
            return;
        }
        final PendingResult pr = goAsync();
        new Thread(new Runnable() {
            public void run() {
                try {
                    if (!prefs(ctx).getBoolean("on", false)) return;
                    armar(ctx, false);
                    revisar(ctx);
                } catch (Throwable t) {
                } finally {
                    try { pr.finish(); } catch (Throwable t2) { }
                }
            }
        }).start();
    }

    static String bajar(String u) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(u + (u.indexOf('?') < 0 ? "?" : "&") + "_=" + System.currentTimeMillis()).openConnection();
            c.setConnectTimeout(5000);
            c.setReadTimeout(7000);
            c.setRequestProperty("Cache-Control", "no-cache");
            if (c.getResponseCode() != 200) return null;
            InputStream is = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = is.read(b)) > 0) bo.write(b, 0, n);
            is.close();
            return bo.toString("UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean agotado(JSONObject l) {
        if (l.optBoolean("ag", false) || l.optInt("ag", 0) == 1) return true;
        JSONArray op = l.optJSONArray("op");
        if (op == null || op.length() == 0) return false;
        for (int i = 0; i < op.length(); i++) {
            JSONObject o = op.optJSONObject(i);
            if (o == null || !(o.optBoolean("ag", false) || o.optInt("ag", 0) == 1)) return false;
        }
        return true;
    }

    static void revisar(Context ctx) throws Exception {
        if (primerPlano) return; /* con la app abierta el aviso lo da la propia app */
        SharedPreferences sp = prefs(ctx);
        String snapS = sp.getString("snap", "");
        if (snapS.length() < 2) return; /* sin una base de lo que el cliente ya vio no se avisa */
        JSONObject old = new JSONObject(snapS);
        HashSet<String> seen = new HashSet<String>();
        JSONArray sa = new JSONArray(sp.getString("seen", "[]"));
        for (int i = 0; i < sa.length(); i++) seen.add(sa.getString(i));
        JSONArray urls = new JSONArray(sp.getString("urls", "[]"));
        JSONObject lite = null;
        for (int i = 0; i < urls.length() && i < 3 && lite == null; i++) {
            String t = bajar(urls.getString(i));
            if (t == null) continue;
            try {
                JSONObject j = new JSONObject(t);
                if (j.has("lite")) lite = j.getJSONObject("lite");
            } catch (Throwable e) { }
        }
        if (lite == null || lite.length() == 0) return;
        String hoy = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
        String mp = sp.getString("mp", "");
        JSONObject cur = new JSONObject();
        Iterator<String> it = lite.keys();
        while (it.hasNext()) {
            String id = it.next();
            JSONObject l = lite.optJSONObject(id);
            if (l == null || agotado(l)) continue;
            double p = l.optDouble("p", 0), pr = p;
            if (Double.isNaN(p)) { p = 0; pr = 0; }
            int of = 0;
            JSONObject o = l.optJSONObject("of");
            if (o != null) {
                double op = o.optDouble("p", 0);
                String h = o.optString("h", "");
                if (!Double.isNaN(op) && op > 0 && op < p && (h.length() == 0 || h.compareTo(hoy) >= 0)) { pr = op; of = 1; }
            }
            String mo = l.optString("mo", "");
            if (mo.length() == 0) mo = mp;
            cur.put(id, new JSONArray().put(pr).put(of).put(mo));
        }
        int nu = 0, of2 = 0, re = 0, vu = 0;
        Iterator<String> k = cur.keys();
        while (k.hasNext()) {
            String id = k.next();
            JSONArray c = cur.getJSONArray(id);
            JSONArray o = old.optJSONArray(id);
            if (o == null) { if (seen.contains(id)) vu++; else nu++; continue; }
            if (!c.optString(2, "").equals(o.optString(2, ""))) continue;
            double cp = c.optDouble(0, 0), op2 = o.optDouble(0, 0);
            if (c.optInt(1, 0) == 1 && o.optInt(1, 0) == 0) of2++;
            else if (cp > 0 && op2 > 0 && cp < op2) re++;
        }
        Iterator<String> k2 = lite.keys();
        while (k2.hasNext()) seen.add(k2.next());
        int tot = nu + of2 + re + vu;
        if (tot > 0) {
            StringBuilder sb = new StringBuilder();
            if (nu > 0) sb.append("🆕 ").append(nu).append(nu == 1 ? " producto nuevo" : " productos nuevos");
            if (of2 > 0) { if (sb.length() > 0) sb.append(" · "); sb.append("🔥 ").append(of2).append(of2 == 1 ? " oferta" : " ofertas"); }
            if (re > 0) { if (sb.length() > 0) sb.append(" · "); sb.append("💸 ").append(re).append(re == 1 ? " rebaja" : " rebajas"); }
            if (vu > 0) { if (sb.length() > 0) sb.append(" · "); sb.append("✅ ").append(vu).append(vu == 1 ? " vuelve a haber" : " vuelven a haber"); }
            notificar(ctx, sp.getString("titulo", "Catálogo"), sb.toString());
        }
        JSONArray sn = new JSONArray();
        for (String s : seen) sn.put(s);
        sp.edit().putString("snap", cur.toString()).putString("seen", sn.toString()).apply();
    }

    static void notificar(Context ctx, String titulo, String texto) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(new NotificationChannel("novedades", "Novedades del catálogo", NotificationManager.IMPORTANCE_DEFAULT));
            Intent li = ctx.getPackageManager().getLaunchIntentForPackage(ctx.getPackageName());
            PendingIntent pi = null;
            if (li != null) pi = PendingIntent.getActivity(ctx, 0, li, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(ctx, "novedades") : new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.stat_notify_chat).setContentTitle(titulo).setContentText(texto).setStyle(new Notification.BigTextStyle().bigText(texto)).setAutoCancel(true);
            if (pi != null) b.setContentIntent(pi);
            nm.notify(ID_NOTI, b.build());
        } catch (Throwable t) { }
    }
}
