#!/usr/bin/env bash
# Deshace inject-nativo.sh (se usa si la compilación con el plugin falla). Se puede ejecutar varias veces.
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
JAVA_ROOT="$ROOT/android/app/src/main/java"
find "$JAVA_ROOT" \( -name "NativoPlugin.java" -o -name "Nucleo.java" -o -name "Imagen.java" -o -name "Segundo.java" \) -delete 2>/dev/null
MAIN=$(find "$JAVA_ROOT" -name "MainActivity.java" 2>/dev/null | head -1)
[ -n "$MAIN" ] && sed -i '/NativoPlugin/d' "$MAIN"
# El servicio «Segundo» ya no existe: se quita del manifest para que no apunte a una clase borrada
MF="$ROOT/android/app/src/main/AndroidManifest.xml"
[ -f "$MF" ] && sed -i '/\.Segundo"/d' "$MF"
echo "plugin Nativo quitado"
