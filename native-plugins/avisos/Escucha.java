package com.tototools.catalogo.plugins;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/** Servicio en primer plano que revisa cada par de minutos si entró un pedido nuevo en GitHub y avisa con una notificación. */
public class Escucha extends Service {
    static final String CANAL_SERV = "escucha_pedidos";
    static final String CANAL_PED = "pedidos_nuevos";
    static final int ID_SERV = 7311;
    static final int ID_AVISO = 7312;
    static final long CADA_MS = 120000L;
    /** true mientras la app está abierta: en ese caso el propio panel avisa y no se duplica. */
    static volatile boolean primerPlano = false;
    private static final AtomicBoolean ocupado = new AtomicBoolean(false);

    @Override
    public IBinder onBind(Intent i) { return null; }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("avisos", Context.MODE_PRIVATE); }

    static void crearCanales(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.createNotificationChannel(new NotificationChannel(CANAL_SERV, "Escuchando pedidos", NotificationManager.IMPORTANCE_MIN));
                    nm.createNotificationChannel(new NotificationChannel(CANAL_PED, "Pedidos nuevos", NotificationManager.IMPORTANCE_HIGH));
                }
            }
        } catch (Throwable t) { }
    }

    static PendingIntent abrirApp(Context c) {
        try {
            Intent abrir = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
            if (abrir == null) return null;
            int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
            return PendingIntent.getActivity(c, 0, abrir, fl);
        } catch (Throwable t) { return null; }
    }

    /** Notificación visible de «pedido nuevo» (también la usa el receptor de SMS). */
    static void avisar(Context c, String titulo, String texto) {
        try {
            crearCanales(c);
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, CANAL_PED) : new Notification.Builder(c);
            b.setContentTitle(titulo).setContentText(texto).setSmallIcon(c.getApplicationInfo().icon).setAutoCancel(true);
            if (Build.VERSION.SDK_INT < 26) b.setDefaults(Notification.DEFAULT_ALL);
            PendingIntent pi = abrirApp(c);
            if (pi != null) b.setContentIntent(pi);
            nm.notify(ID_AVISO, b.build());
        } catch (Throwable t) { }
    }

    private void programar() {
        try {
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent it = new Intent(this, Escucha.class);
            it.setAction("revisar");
            int fl = Build.VERSION.SDK_INT >= 23 ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE) : PendingIntent.FLAG_UPDATE_CURRENT;
            PendingIntent pi = PendingIntent.getService(this, 7313, it, fl);
            long cuando = System.currentTimeMillis() + CADA_MS;
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cuando, pi);
            else am.set(AlarmManager.RTC_WAKEUP, cuando, pi);
        } catch (Throwable t) { }
    }

    static void cancelarAlarma(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent it = new Intent(c, Escucha.class);
            it.setAction("revisar");
            int fl = Build.VERSION.SDK_INT >= 23 ? (PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE) : PendingIntent.FLAG_UPDATE_CURRENT;
            am.cancel(PendingIntent.getService(c, 7313, it, fl));
        } catch (Throwable t) { }
    }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        try {
            crearCanales(this);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CANAL_SERV) : new Notification.Builder(this);
            b.setContentTitle("Catálogo").setContentText("Atento a los pedidos nuevos").setSmallIcon(getApplicationInfo().icon).setOngoing(true);
            if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MIN);
            PendingIntent pi = abrirApp(this);
            if (pi != null) b.setContentIntent(pi);
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID_SERV, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID_SERV, n);
        } catch (Throwable t) { }
        programar();
        if (ocupado.compareAndSet(false, true)) {
            final Context ctx = getApplicationContext();
            Thread h = new Thread(new Runnable() {
                public void run() {
                    PowerManager.WakeLock wl = null;
                    try {
                        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
                        if (pm != null) { wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "catalogo:pedidos"); wl.acquire(30000L); }
                        revisar(ctx);
                    } catch (Throwable t) { }
                    finally {
                        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Throwable t2) { }
                        ocupado.set(false);
                    }
                }
            });
            h.setDaemon(true);
            h.start();
        }
        return START_STICKY;
    }

    /** Pide a GitHub los Issues abiertos con etiqueta «pedido». Si hay alguno con número mayor al último visto, avisa. */
    static void revisar(Context c) throws Exception {
        SharedPreferences sp = prefs(c);
        String owner = sp.getString("owner", ""), repo = sp.getString("repo", ""), token = sp.getString("token", "");
        if (owner.length() == 0 || repo.length() == 0 || token.length() == 0) return;
        HttpURLConnection cx = null;
        String cuerpo;
        try {
            URL u = new URL("https://api.github.com/repos/" + owner + "/" + repo + "/issues?state=open&labels=pedido&per_page=30&sort=created&direction=desc");
            cx = (HttpURLConnection) u.openConnection();
            cx.setConnectTimeout(15000);
            cx.setReadTimeout(20000);
            cx.setRequestProperty("Authorization", "Bearer " + token);
            cx.setRequestProperty("Accept", "application/vnd.github+json");
            cx.setRequestProperty("User-Agent", "catalogo-panel");
            if (cx.getResponseCode() != 200) return;
            InputStream in = cx.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String ln;
            while ((ln = br.readLine()) != null) sb.append(ln);
            br.close();
            cuerpo = sb.toString();
        } finally {
            if (cx != null) cx.disconnect();
        }
        JSONArray arr = new JSONArray(cuerpo);
        long ultimo = sp.getLong("ultimo", -1L), max = 0L;
        int nuevos = 0;
        for (int k = 0; k < arr.length(); k++) {
            JSONObject o = arr.getJSONObject(k);
            long num = o.optLong("number", 0L);
            if (num > max) max = num;
            String titulo = o.optString("title", "");
            if (ultimo >= 0 && num > ultimo && titulo.startsWith("Pedido ")) nuevos++;
        }
        if (max > ultimo) sp.edit().putLong("ultimo", max).apply();
        if (nuevos > 0 && !primerPlano) {
            avisar(c, nuevos == 1 ? "Pedido nuevo" : nuevos + " pedidos nuevos", "Entró en tu tienda. Toca para verlo.");
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
    }
}
