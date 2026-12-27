#!/usr/bin/env bash
# Deshace inject-novedades.sh (si compilar con las notificaciones nativas fallo).
ROOT="$(cd "$(dirname "$0")" && pwd)"; ANDROID="$ROOT/android"
JAVA_ROOT="$ANDROID/app/src/main/java"
MF="$ANDROID/app/src/main/AndroidManifest.xml"
MAIN=$(find "$JAVA_ROOT" -name "MainActivity.java" | head -1)
[ -f "$MAIN.nov.bak" ] && cp "$MAIN.nov.bak" "$MAIN"
[ -f "$MF.nov.bak" ] && cp "$MF.nov.bak" "$MF"
find "$JAVA_ROOT" \( -name "NovedadesPlugin.java" -o -name "NovedadesAlarma.java" \) -delete
echo "notificaciones nativas quitadas"
