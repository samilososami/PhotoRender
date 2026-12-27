package com.samilososami.photorender;

import java.io.*;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/**
 * Non-destructive axis-aligned selection. Keep full triangles, never invent a cap or move a vertex.
 */
final class ViewerCrop {
  static int[] full() {
    return new int[] {0, 100, 0, 100, 0, 100};
  }

  static boolean full(int[] range) {
    return Arrays.equals(range, full());
  }

  static double coordinate(ViewerMesh m, int axis, int value) {
    return m.min[axis] + ((double) m.max[axis] - m.min[axis]) * (value / 100.0);
  }

  static ViewerMesh select(ViewerMesh m, int[] limits, BooleanSupplier cancelled)
      throws IOException {
    if (limits == null || limits.length != 6) throw new IOException("Invalid trim limits.");
    double[] low = new double[3], high = new double[3];
    for (int j = 0; j < 3; j++) {
      int l = limits[j * 2], h = limits[j * 2 + 1];
      if (l < 0 || h > 100 || l > h) throw new IOException("Invalid trim limits.");
      low[j] = coordinate(m, j, l);
      high[j] = coordinate(m, j, h);
    }
    if (full(limits)) return m;
    int n = m.vertices(), f = m.faces();
    Runtime rt = Runtime.getRuntime();
    long free = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory());
    if (n > 500000 || f > 1500000 || 25L * n + 12L * f > Math.min(free / 2, 80L * 1024 * 1024))
      throw new IOException("This model is too large to trim safely on this device.");
    boolean[] inside = new boolean[n];
    int[] map = new int[n];
    Arrays.fill(map, -1);
    for (int i = 0; i < n; i++) {
      if ((i & 4095) == 0) check(cancelled);
      boolean ok = true;
      for (int a = 0; a < 3; a++) {
        double v = m.xyz[i * 3 + a];
        if (v < low[a] || v > high[a]) {
          ok = false;
          break;
        }
      }
      inside[i] = ok;
    }
    int faces = 0, nv = 0;
    if (f > 0) {
      for (int i = 0; i < m.tri.length; i += 3) {
        if ((i % 12288) == 0) check(cancelled);
        int a = m.tri[i], b = m.tri[i + 1], c = m.tri[i + 2];
        if (inside[a] && inside[b] && inside[c]) {
          faces++;
          map[a] = map[b] = map[c] = -2;
        }
      }
    } else {
      for (int i = 0; i < n; i++) if (inside[i]) map[i] = -2;
    }
    for (int i = 0; i < n; i++) if (map[i] == -2) map[i] = nv++;
    float[] xyz = new float[nv * 3], min = m.min.clone(), max = m.max.clone();
    byte[] rgba = new byte[nv * 4];
    int[] tri = new int[faces * 3];
    if (nv > 0) {
      Arrays.fill(min, Float.POSITIVE_INFINITY);
      Arrays.fill(max, Float.NEGATIVE_INFINITY);
    }
    for (int i = 0; i < n; i++) {
      if ((i & 4095) == 0) check(cancelled);
      int j = map[i];
      if (j < 0) continue;
      for (int a = 0; a < 3; a++) {
        float v = m.xyz[i * 3 + a];
        xyz[j * 3 + a] = v;
        min[a] = Math.min(v, min[a]);
        max[a] = Math.max(v, max[a]);
      }
      System.arraycopy(m.rgba, i * 4, rgba, j * 4, 4);
    }
    for (int i = 0, k = 0; i < m.tri.length; i += 3) {
      if ((i % 12288) == 0) check(cancelled);
      int a = map[m.tri[i]], b = map[m.tri[i + 1]], c = map[m.tri[i + 2]];
      if (a >= 0 && b >= 0 && c >= 0) {
        tri[k++] = a;
        tri[k++] = b;
        tri[k++] = c;
      }
    }
    return new ViewerMesh(xyz, rgba, tri, min, max);
  }

  private static void check(BooleanSupplier stop) throws IOException {
    if (Thread.currentThread().isInterrupted() || stop.getAsBoolean())
      throw new InterruptedIOException();
  }
}
