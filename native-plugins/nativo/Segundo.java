package com.tototools.catalogo.plugins;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Servicio en primer plano: mantiene viva la app (y despierta el procesador) mientras se generan imágenes o se publica. */
public class Segundo extends Service {
    static final String CANAL = "trabajo_largo";
    static final int ID = 7301;
    private PowerManager.WakeLock wl;

    @Override
    public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent i, int flags, int startId) {
        String texto = i != null && i.getStringExtra("texto") != null ? i.getStringExtra("texto") : "Trabajando…";
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && nm != null) {
                NotificationChannel c = new NotificationChannel(CANAL, "Trabajo en segundo plano", NotificationManager.IMPORTANCE_LOW);
                nm.createNotificationChannel(c);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CANAL) : new Notification.Builder(this);
            b.setContentTitle("Catálogo").setContentText(texto).setSmallIcon(getApplicationInfo().icon).setOngoing(true);
            Intent abrir = getPackageManager().getLaunchIntentForPackage(getPackageName());
            if (abrir != null) {
                int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0;
                b.setContentIntent(PendingIntent.getActivity(this, 0, abrir, fl));
            }
            Notification n = b.build();
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(ID, n);
            if (wl == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "catalogo:trabajo");
                    wl.acquire(60 * 60 * 1000L);
                }
            }
        } catch (Throwable t) { /* sin servicio, la app sigue como antes */ }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        try { if (wl != null && wl.isHeld()) wl.release(); } catch (Throwable t) { }
        wl = null;
        super.onDestroy();
    }
}
