#!/usr/bin/env bash
# Añade el plugin "Avisos": notificación de pedido nuevo y pedidos que llegan por SMS sin internet.
# Si algo falla aquí, el workflow compila igual sin él (se vuelve a intentar con quitar-avisos.sh).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANDROID="$ROOT/android"
SRC="$ROOT/native-plugins/avisos"
JAVA_ROOT="$ANDROID/app/src/main/java"
MAIN=$(find "$JAVA_ROOT" -name "MainActivity.java" | head -1)
[ -n "$MAIN" ] || { echo "MainActivity.java no encontrado"; exit 1; }
REL=$(dirname "${MAIN#$JAVA_ROOT/}")
PKG=$(echo "$REL/plugins" | tr '/' '.')
DEST="$JAVA_ROOT/$REL/plugins"
mkdir -p "$DEST"
for f in Escucha SmsPedidos AvisosPlugin; do
  sed "s/^package .*;/package $PKG;/" "$SRC/$f.java" > "$DEST/$f.java"
done
MF="$ANDROID/app/src/main/AndroidManifest.xml"
python3 - "$MF" "$PKG" <<'PY2'
import sys
from pathlib import Path
p = Path(sys.argv[1]); pkg = sys.argv[2]; t = p.read_text()
if ".Escucha" not in t:
    perms = ""
    for n in ["FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC", "POST_NOTIFICATIONS", "RECEIVE_SMS", "READ_SMS", "WAKE_LOCK"]:
        if "android.permission." + n + '"' not in t:
            perms += '    <uses-permission android:name="android.permission.%s" />\n' % n
    t = t.replace("<application", perms + "    <application", 1)
    comp = '    <service android:name="%s.Escucha" android:exported="false" android:foregroundServiceType="dataSync" />\n' % pkg
    comp += '    <receiver android:name="%s.SmsPedidos" android:exported="true" android:permission="android.permission.BROADCAST_SMS"><intent-filter android:priority="999"><action android:name="android.provider.Telephony.SMS_RECEIVED" /></intent-filter></receiver>\n' % pkg
    t = t.replace("</application>", comp + "    </application>", 1)
    p.write_text(t)
print("manifest listo")
PY2
python3 - "$MAIN" "$PKG" <<'PY'
import sys, re
from pathlib import Path
p = Path(sys.argv[1]); pkg = sys.argv[2]; t = p.read_text()
if "AvisosPlugin" in t:
    print("Ya registrado"); sys.exit(0)
imp = "import %s.AvisosPlugin;" % pkg
t = re.sub(r"^(package [^;]+;)", r"\1\n" + imp, t, count=1, flags=re.M)
if "registerPlugin(NativoPlugin.class);" in t:
    t = t.replace("registerPlugin(NativoPlugin.class);", "registerPlugin(NativoPlugin.class);\n        registerPlugin(AvisosPlugin.class);", 1)
elif "registerPlugin(BackupPlugin.class);" in t:
    t = t.replace("registerPlugin(BackupPlugin.class);", "registerPlugin(BackupPlugin.class);\n        registerPlugin(AvisosPlugin.class);", 1)
elif "super.onCreate(savedInstanceState);" in t:
    t = t.replace("super.onCreate(savedInstanceState);", "registerPlugin(AvisosPlugin.class);\n        super.onCreate(savedInstanceState);", 1)
else:
    t = re.sub(r"public class MainActivity extends BridgeActivity\s*\{\s*\}",
      "public class MainActivity extends BridgeActivity {\n    @Override\n    public void onCreate(android.os.Bundle savedInstanceState) {\n        registerPlugin(AvisosPlugin.class);\n        super.onCreate(savedInstanceState);\n    }\n}", t, count=1)
p.write_text(t)
print(t)
PY
echo "inject-avisos: listo"
