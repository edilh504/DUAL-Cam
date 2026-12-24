package com.dualcam.v3;
import android.graphics.Bitmap;
import java.io.*;

class Lut {
  private final int n;
  private final int[] table;
  private Lut(int n, int[] t) { this.n = n; table = t; }

  static Lut load(InputStream s) throws IOException {
    BufferedReader r = new BufferedReader(new InputStreamReader(s));
    int n = 0, i = 0;
    int[] t = null;
    for (String l; (l = r.readLine()) != null; ) {
      String[] p = l.trim().split("\\s+");
      if (p[0].equals("LUT_3D_SIZE")) {
        n = Integer.parseInt(p[1]);
        if (n < 2 || n > 65) throw new IOException("Tamaño de LUT no válido");
        t = new int[n * n * n];
      } else if (t != null && p.length == 3 && i < t.length && "-.0123456789".indexOf(p[0].charAt(0)) >= 0) {
        t[i++] = 0xFF000000 | to8(p[0]) << 16 | to8(p[1]) << 8 | to8(p[2]);
      }
    }
    if (t == null || i != t.length) throw new IOException("Archivo .cube incompleto");
    return new Lut(n, t);
  }
  private static int to8(String v) { return Math.max(0, Math.min(255, Math.round(Float.parseFloat(v) * 255))); }

  Bitmap apply(Bitmap src) {
    int w = src.getWidth(), h = src.getHeight();
    int[] px = new int[w * h];
    src.getPixels(px, 0, w, 0, 0, w, h);
    int[] q = new int[256];
    for (int v = 0; v < 256; v++) q[v] = (v * (n - 1) + 127) / 255;
    for (int i = 0; i < px.length; i++) {
      int c = px[i];
      px[i] = table[q[c >> 16 & 255] + n * (q[c >> 8 & 255] + n * q[c & 255])];
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
  }
}
