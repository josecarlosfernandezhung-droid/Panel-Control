#!/usr/bin/env bash
# Deshace inject-avisos.sh (se usa si la compilación con ese plugin falla). Se puede ejecutar varias veces.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAVA_ROOT="$ROOT/android/app/src/main/java"
find "$JAVA_ROOT" \( -name "Escucha.java" -o -name "SmsPedidos.java" -o -name "AvisosPlugin.java" \) -delete 2>/dev/null
MAIN=$(find "$JAVA_ROOT" -name "MainActivity.java" 2>/dev/null | head -1)
[ -n "$MAIN" ] && sed -i '/AvisosPlugin/d' "$MAIN"
MF="$ROOT/android/app/src/main/AndroidManifest.xml"
[ -f "$MF" ] && sed -i -e '/\.Escucha"/d' -e '/\.SmsPedidos"/d' "$MF"
echo "plugin Avisos quitado"
