package com.tototools.catalogo.plugins;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** Puente entre el catálogo (JavaScript) y la revisión en segundo plano de novedades. */
@CapacitorPlugin(name = "Novedades")
public class NovedadesPlugin extends Plugin {

    @Override
    protected void handleOnResume() {
        super.handleOnResume();
        NovedadesAlarma.primerPlano = true;
    }

    @Override
    protected void handleOnPause() {
        super.handleOnPause();
        NovedadesAlarma.primerPlano = false;
    }

    /** Guarda lo que el cliente ya vio y programa la revisión periódica (on=false la apaga). */
    @PluginMethod
    public void programar(PluginCall call) {
        try {
            Context ctx = getContext();
            boolean on = call.getBoolean("on", true);
            SharedPreferences.Editor ed = NovedadesAlarma.prefs(ctx).edit();
            JSArray urls = call.getArray("urls");
            if (urls != null) ed.putString("urls", urls.toString());
            ed.putString("titulo", call.getString("titulo", "Catálogo"));
            ed.putString("mp", call.getString("mp", ""));
            JSObject snap = call.getObject("snap");
            if (snap != null) ed.putString("snap", snap.toString());
            JSArray seen = call.getArray("seen");
            if (seen != null) ed.putString("seen", seen.toString());
            Integer min = call.getInt("min", 30);
            ed.putInt("min", Math.max(15, min == null ? 30 : min.intValue()));
            ed.putBoolean("on", on);
            ed.apply();
            if (on) {
                if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
                    try { getActivity().requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 7412); } catch (Throwable t) { }
                }
                NovedadesAlarma.armar(ctx, false);
            } else {
                NovedadesAlarma.cancelar(ctx);
            }
        } catch (Throwable t) { }
        call.resolve();
    }

    /** Abre el ajuste del teléfono para que Android no frene la revisión con la pantalla bloqueada (ahorro de batería). */
    @PluginMethod
    public void sinRestricciones(PluginCall call) {
        try {
            Context ctx = getContext();
            Intent it = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.getPackageName()));
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(it);
        } catch (Throwable t) {
            try {
                Intent it2 = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getContext().getPackageName()));
                it2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                getContext().startActivity(it2);
            } catch (Throwable t2) { }
        }
        call.resolve();
    }

    @PluginMethod
    public void ping(PluginCall call) {
        JSObject r = new JSObject();
        r.put("ok", true);
        call.resolve(r);
    }
}
