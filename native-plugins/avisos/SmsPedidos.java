package com.tototools.catalogo.plugins;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import org.json.JSONArray;
import org.json.JSONObject;

/** Recibe SMS aunque no haya internet: si el texto lleva la etiqueta [ref:…] de un pedido, lo guarda para que el panel lo lea al abrirse. */
public class SmsPedidos extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            if (intent == null || !"android.provider.Telephony.SMS_RECEIVED".equals(intent.getAction())) return;
            SmsMessage[] ms = Telephony.Sms.Intents.getMessagesFromIntent(intent);
            if (ms == null || ms.length == 0) return;
            StringBuilder sb = new StringBuilder();
            String de = "";
            for (int k = 0; k < ms.length; k++) {
                if (ms[k] == null) continue;
                if (de.length() == 0 && ms[k].getOriginatingAddress() != null) de = ms[k].getOriginatingAddress();
                String b = ms[k].getMessageBody();
                if (b != null) sb.append(b);
            }
            String texto = sb.toString();
            if (texto.indexOf("[ref:") < 0) return;
            synchronized (SmsPedidos.class) {
                SharedPreferences sp = Escucha.prefs(ctx);
                JSONArray arr;
                try { arr = new JSONArray(sp.getString("sms", "[]")); } catch (Throwable t) { arr = new JSONArray(); }
                JSONObject o = new JSONObject();
                o.put("t", System.currentTimeMillis());
                o.put("de", de);
                o.put("tx", texto);
                arr.put(o);
                while (arr.length() > 100) arr.remove(0);
                sp.edit().putString("sms", arr.toString()).apply();
            }
            if (!Escucha.primerPlano) Escucha.avisar(ctx, "Pedido nuevo por SMS", "Llegó sin internet. Toca para verlo.");
        } catch (Throwable t) { }
    }
}
