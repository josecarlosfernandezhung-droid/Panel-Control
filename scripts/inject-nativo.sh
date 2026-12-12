#!/usr/bin/env bash
# Añade el plugin "Nativo" (restaurar copias, armar catálogo compartido) junto al de copias.
# Si algo falla aquí, el workflow compila igual sin él (el panel usa su camino de siempre).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANDROID="$ROOT/android"
SRC="$ROOT/native-plugins/nativo"
JAVA_ROOT="$ANDROID/app/src/main/java"
MAIN=$(find "$JAVA_ROOT" -name "MainActivity.java" | head -1)
[ -n "$MAIN" ] || { echo "MainActivity.java no encontrado"; exit 1; }
REL=$(dirname "${MAIN#$JAVA_ROOT/}")
PKG=$(echo "$REL/plugins" | tr '/' '.')
DEST="$JAVA_ROOT/$REL/plugins"
mkdir -p "$DEST"
for f in Nucleo Imagen Segundo NativoPlugin; do
  sed "s/^package .*;/package $PKG;/" "$SRC/$f.java" > "$DEST/$f.java"
done
# Permisos y servicio en primer plano (trabajo en segundo plano)
MF="$ANDROID/app/src/main/AndroidManifest.xml"
python3 - "$MF" "$PKG" <<'PY2' || echo "manifest: no se pudo ajustar (el panel sigue igual)"
import sys
from pathlib import Path
p = Path(sys.argv[1]); pkg = sys.argv[2]; t = p.read_text()
if "Segundo" not in t:
    perms = ""
    for n in ["FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC", "POST_NOTIFICATIONS", "WAKE_LOCK"]:
        if "android.permission." + n + '"' not in t:
            perms += '    <uses-permission android:name="android.permission.%s" />\n' % n
    t = t.replace("<application", perms + "    <application", 1)
    t = t.replace("</application>", '    <service android:name="%s.Segundo" android:exported="false" android:foregroundServiceType="dataSync" />\n    </application>' % pkg, 1)
    p.write_text(t)
print("manifest listo")
PY2
python3 - "$MAIN" "$PKG" <<'PY'
import sys, re
from pathlib import Path
p = Path(sys.argv[1]); pkg = sys.argv[2]; t = p.read_text()
if "NativoPlugin" in t:
    print("Ya registrado"); sys.exit(0)
imp = "import %s.NativoPlugin;" % pkg
t = re.sub(r"^(package [^;]+;)", r"\1\n" + imp, t, count=1, flags=re.M)
if "registerPlugin(BackupPlugin.class);" in t:
    t = t.replace("registerPlugin(BackupPlugin.class);", "registerPlugin(BackupPlugin.class);\n        registerPlugin(NativoPlugin.class);", 1)
elif "super.onCreate(savedInstanceState);" in t:
    t = t.replace("super.onCreate(savedInstanceState);", "registerPlugin(NativoPlugin.class);\n        super.onCreate(savedInstanceState);", 1)
else:
    t = re.sub(r"public class MainActivity extends BridgeActivity\s*\{\s*\}",
      "public class MainActivity extends BridgeActivity {\n    @Override\n    public void onCreate(android.os.Bundle savedInstanceState) {\n        registerPlugin(NativoPlugin.class);\n        super.onCreate(savedInstanceState);\n    }\n}", t, count=1)
p.write_text(t)
print(t)
PY
echo "inject-nativo: listo"
