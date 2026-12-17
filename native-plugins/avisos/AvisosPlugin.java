package com.tototools.catalogo.plugins;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** Avisos de pedidos nuevos (notificación) y pedidos que llegan por SMS sin internet. */
@CapacitorPlugin(name = "Avisos")
public class AvisosPlugin extends Plugin {

    @Override
    protected void handleOnResume() {
        super.handleOnResume();
        Escucha.primerPlano = true;
    }

    @Override
    protected void handleOnPause() {
        super.handleOnPause();
        Escucha.primerPlano = false;
    }

    @PluginMethod
    public void ping(PluginCall call) {
        JSObject r = new JSObject();
        r.put("ok", true);
        call.resolve(r);
    }

    /** Enciende o apaga la vigilancia de pedidos nuevos. */
    @PluginMethod
    public void escuchar(PluginCall call) {
        try {
            Context ctx = getContext();
            boolean on = call.getBoolean("on", false);
            Intent it = new Intent(ctx, Escucha.class);
            if (on) {
                String owner = call.getString("owner", ""), repo = call.getString("repo", ""), token = call.getString("token", "");
                SharedPreferences sp = Escucha.prefs(ctx);
                String antes = sp.getString("owner", "") + "/" + sp.getString("repo", "");
                SharedPreferences.Editor ed = sp.edit();
                ed.putString("owner", owner).putString("repo", repo).putString("token", token);
                if (!antes.equals(owner + "/" + repo)) ed.remove("ultimo");
                ed.apply();
                if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                    try { getActivity().requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7302); } catch (Throwable t) { }
                }
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(it); else ctx.startService(it);
            } else {
                Escucha.cancelarAlarma(ctx);
                ctx.stopService(it);
            }
        } catch (Throwable t) { }
        call.resolve();
    }

    /** Pide el permiso de recibir SMS (para los pedidos que llegan por mensaje). */
    @PluginMethod
    public void permisoSms(PluginCall call) {
        JSObject r = new JSObject();
        boolean ok = false;
        try {
            Context ctx = getContext();
            ok = Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission("android.permission.RECEIVE_SMS") == PackageManager.PERMISSION_GRANTED;
            if (!ok) getActivity().requestPermissions(new String[]{"android.permission.RECEIVE_SMS", "android.permission.READ_SMS"}, 7303);
        } catch (Throwable t) { }
        r.put("ok", ok);
        call.resolve(r);
    }

    @PluginMethod
    public void estadoSms(PluginCall call) {
        JSObject r = new JSObject();
        boolean ok = false;
        try {
            ok = Build.VERSION.SDK_INT < 23 || getContext().checkSelfPermission("android.permission.RECEIVE_SMS") == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { }
        r.put("ok", ok);
        call.resolve(r);
    }

    /** Entrega los SMS de pedidos guardados y los borra de la bandeja interna. */
    @PluginMethod
    public void sms(PluginCall call) {
        JSObject r = new JSObject();
        JSArray items = new JSArray();
        try {
            synchronized (SmsPedidos.class) {
                SharedPreferences sp = Escucha.prefs(getContext());
                String s = sp.getString("sms", "[]");
                try { items = new JSArray(s); } catch (Throwable t) { items = new JSArray(); }
                sp.edit().remove("sms").apply();
                /* Respaldo: también se revisa la bandeja de entrada por si el receptor no llegó a despertar (ahorro de batería, etc.) */
                try {
                    if (Build.VERSION.SDK_INT < 23 || getContext().checkSelfPermission("android.permission.READ_SMS") == PackageManager.PERMISSION_GRANTED) {
                        long desde = sp.getLong("bandeja", System.currentTimeMillis() - 3L * 24L * 3600L * 1000L), max = desde;
                        Cursor c = getContext().getContentResolver().query(Uri.parse("content://sms/inbox"), new String[]{"address", "body", "date"}, "date > ? AND body LIKE ?", new String[]{String.valueOf(desde), "%[ref:%"}, "date ASC");
                        if (c != null) {
                            try {
                                while (c.moveToNext() && items.length() < 100) {
                                    JSObject o = new JSObject();
                                    o.put("de", c.getString(0));
                                    o.put("tx", c.getString(1));
                                    long d = c.getLong(2);
                                    o.put("t", d);
                                    if (d > max) max = d;
                                    items.put(o);
                                }
                            } finally { c.close(); }
                        }
                        if (max > desde) sp.edit().putLong("bandeja", max).apply();
                    }
                } catch (Throwable t2) { }
            }
        } catch (Throwable t) { }
        r.put("items", items);
        call.resolve(r);
    }
}
