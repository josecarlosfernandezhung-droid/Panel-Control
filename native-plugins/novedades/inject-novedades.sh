#!/usr/bin/env bash
# Añade al APK del catalogo las notificaciones nativas de novedades (funcionan con la pantalla bloqueada).
# Si algo falla, deja todo como estaba y el APK se compila igual sin ellas.
ROOT="$(cd "$(dirname "$0")" && pwd)"
ANDROID="$ROOT/android"; SRC="$ROOT/native"
JAVA_ROOT="$ANDROID/app/src/main/java"
MAIN=$(find "$JAVA_ROOT" -name "MainActivity.java" | head -1)
MF="$ANDROID/app/src/main/AndroidManifest.xml"
[ -n "$MAIN" ] && [ -f "$MF" ] || { echo "sin MainActivity/manifest: no se agregan notificaciones nativas"; exit 0; }
cp "$MAIN" "$MAIN.nov.bak"; cp "$MF" "$MF.nov.bak"
REL=$(dirname "${MAIN#$JAVA_ROOT/}")
PKG=$(echo "$REL/plugins" | tr '/' '.')
DEST="$JAVA_ROOT/$REL/plugins"
mkdir -p "$DEST"
for f in NovedadesPlugin NovedadesAlarma; do
  sed "s/^package .*;/package $PKG;/" "$SRC/$f.java" > "$DEST/$f.java"
done
python3 - "$MF" "$MAIN" "$PKG" <<'PY'
import sys, re
from pathlib import Path
mf = Path(sys.argv[1]); main = Path(sys.argv[2]); pkg = sys.argv[3]
t = mf.read_text()
if ".NovedadesAlarma" not in t:
    perms = ""
    for n in ["POST_NOTIFICATIONS", "RECEIVE_BOOT_COMPLETED", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", "INTERNET"]:
        if "android.permission." + n + '"' not in t:
            perms += '    <uses-permission android:name="android.permission.%s" />\n' % n
    t = t.replace("<application", perms + "    <application", 1)
    comp = '    <receiver android:name="%s.NovedadesAlarma" android:exported="true"><intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /><action android:name="android.intent.action.MY_PACKAGE_REPLACED" /></intent-filter></receiver>\n' % pkg
    t = t.replace("</application>", comp + "    </application>", 1)
    assert ".NovedadesAlarma" in t
    mf.write_text(t)
m = main.read_text()
if "NovedadesPlugin" not in m:
    imp = "import %s.NovedadesPlugin;" % pkg
    m = re.sub(r"^(package [^;]+;)", r"\1\n" + imp, m, count=1, flags=re.M)
    if "registerPlugin(" in m:
        m = re.sub(r"(registerPlugin\([A-Za-z]+\.class\);)", r"\1\n        registerPlugin(NovedadesPlugin.class);", m, count=1)
    elif "super.onCreate(savedInstanceState);" in m:
        m = m.replace("super.onCreate(savedInstanceState);", "registerPlugin(NovedadesPlugin.class);\n        super.onCreate(savedInstanceState);", 1)
    else:
        m2 = re.sub(r"public class MainActivity extends BridgeActivity\s*\{\s*\}", "public class MainActivity extends BridgeActivity {\n    @Override\n    public void onCreate(android.os.Bundle savedInstanceState) {\n        registerPlugin(NovedadesPlugin.class);\n        super.onCreate(savedInstanceState);\n    }\n}", m, count=1)
        assert m2 != m
        m = m2
    assert "registerPlugin(NovedadesPlugin.class)" in m
    main.write_text(m)
print("notificaciones nativas: listo")
PY
if [ $? -ne 0 ]; then
  echo "fallo al agregar notificaciones nativas: se deja como estaba"
  cp "$MAIN.nov.bak" "$MAIN"; cp "$MF.nov.bak" "$MF"; rm -f "$DEST/NovedadesPlugin.java" "$DEST/NovedadesAlarma.java"
fi
exit 0
