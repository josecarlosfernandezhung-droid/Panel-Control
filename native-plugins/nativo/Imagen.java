package com.tototools.catalogo.plugins;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.os.Build;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;

/** Reducir y comprimir fotos a WebP directo desde archivos (sin pasar por JavaScript). */
public class Imagen {

    public static class Medida { public int ancho, alto; }

    public static Medida medir(File f) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(f.getPath(), o);
        Medida m = new Medida(); m.ancho = o.outWidth; m.alto = o.outHeight;
        return m;
    }

    static int rotacion(File f) {
        try {
            int ori = new ExifInterface(f.getPath()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (ori == ExifInterface.ORIENTATION_ROTATE_90) return 90;
            if (ori == ExifInterface.ORIENTATION_ROTATE_180) return 180;
            if (ori == ExifInterface.ORIENTATION_ROTATE_270) return 270;
        } catch (Throwable e) { }
        return 0;
    }

    /** Realce suave (máscara de enfoque 3x3) para devolver la nitidez que se pierde al reducir la foto. */
    static Bitmap realzar(Bitmap b) {
        try {
            final int w = b.getWidth(), h = b.getHeight();
            if (w < 3 || h < 3 || (long) w * h > 6000000L) return b;
            Bitmap m = (b.isMutable() && b.getConfig() == Bitmap.Config.ARGB_8888) ? b : b.copy(Bitmap.Config.ARGB_8888, true);
            if (m == null) return b;
            int[] px = new int[w * h];
            m.getPixels(px, 0, w, 0, 0, w, h);
            int[] out = new int[w * h];
            final float a = 0.6f;
            for (int y = 0; y < h; y++) {
                int y0 = y > 0 ? y - 1 : y, y1 = y < h - 1 ? y + 1 : y;
                for (int x = 0; x < w; x++) {
                    int x0 = x > 0 ? x - 1 : x, x1 = x < w - 1 ? x + 1 : x;
                    int c = px[y * w + x], res = c & 0xFF000000;
                    for (int s = 0; s <= 16; s += 8) {
                        int sum = ((px[y0 * w + x0] >> s) & 255) + ((px[y0 * w + x] >> s) & 255) + ((px[y0 * w + x1] >> s) & 255)
                                + ((px[y * w + x0] >> s) & 255) + ((c >> s) & 255) + ((px[y * w + x1] >> s) & 255)
                                + ((px[y1 * w + x0] >> s) & 255) + ((px[y1 * w + x] >> s) & 255) + ((px[y1 * w + x1] >> s) & 255);
                        int v0 = (c >> s) & 255;
                        int v = Math.round(v0 + a * (v0 - sum / 9f));
                        if (v < 0) v = 0; else if (v > 255) v = 255;
                        res |= v << s;
                    }
                    out[y * w + x] = res;
                }
            }
            m.setPixels(out, 0, w, 0, 0, w, h);
            if (m != b) b.recycle();
            return m;
        } catch (Throwable e) { return b; }
    }

    /** Lee la foto, la deja con el lado mayor <= lado (sin agrandar) y la guarda en WebP con calidad 0-100. Devuelve el tamaño final. */
    public static long reducir(File origen, File destino, int lado, int calidad) throws IOException {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(origen.getPath(), o);
        if (o.outWidth <= 0 || o.outHeight <= 0) throw new IOException("Imagen no válida");
        int mayor = Math.max(o.outWidth, o.outHeight), muestra = 1;
        while (mayor / (muestra * 2) >= lado) muestra *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = muestra;
        d.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap b = BitmapFactory.decodeFile(origen.getPath(), d);
        if (b == null) throw new IOException("No se pudo leer la imagen");
        int rot = rotacion(origen);
        float k = Math.min(1f, (float) lado / Math.max(b.getWidth(), b.getHeight()));
        if (k < 1f || rot != 0) {
            Matrix m = new Matrix();
            if (k < 1f) m.postScale(k, k);
            if (rot != 0) m.postRotate(rot);
            Bitmap n = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
            if (n != b) { b.recycle(); b = n; }
        }
        if (k < 1f) b = realzar(b); // al reducir se pierde nitidez: se devuelve con un realce suave
        if (b.hasAlpha()) { // fondo blanco, como en el panel
            Bitmap w = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(w); c.drawColor(Color.WHITE); c.drawBitmap(b, 0, 0, null);
            b.recycle(); b = w;
        }
        File tmp = new File(destino.getPath() + ".tmp");
        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16)) {
            Bitmap.CompressFormat fmt = Build.VERSION.SDK_INT >= 30 ? Bitmap.CompressFormat.WEBP_LOSSY : Bitmap.CompressFormat.WEBP;
            if (!b.compress(fmt, Math.min(95, calidad + 6), os)) throw new IOException("No se pudo comprimir");
        } finally { b.recycle(); }
        if (destino.exists()) destino.delete();
        if (!tmp.renameTo(destino)) throw new IOException("No se pudo guardar la imagen");
        return destino.length();
    }
}
