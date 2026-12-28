package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.util.*;

/**
 * Plane-sweep multi-view stereo. Hypotheses live in calibrated camera-Z; both reverse-view
 * reprojection verification and photometric uniqueness are required before final fusion.
 */
final class ReconStereo {
  static double[] range(View a, List<View> nearby) {
    double[] samples = new double[a.n + 16];
    int n = 0;
    for (int i = 0; i < a.n; i += 2) if (independent(a.support[i])) samples[n++] = a.z[i];
    if (a.featureDepth != null)
      for (float z : a.featureDepth) if (z > 0 && n < samples.length) samples[n++] = z;
    if (n >= 18) {
      Arrays.sort(samples, 0, n);
      return new double[] {Math.max(.016, samples[n / 25] * .65), samples[n - 1 - n / 25] * 1.55};
    }
    // Intersection of optical axes only selects a search interval: it is NOT evidence for any
    // surfaces.
    n = 0;
    for (View b : nearby) {
      double cos = dot(a.r, 6, b.r, 6), den = 1 - cos * cos;
      if (den < .002) continue;
      double[] w = {a.c[0] - b.c[0], a.c[1] - b.c[1], a.c[2] - b.c[2]};
      double wa = dot(w, 0, a.r, 6),
          wb = dot(w, 0, b.r, 6),
          t = (cos * wb - wa) / den,
          s = (wb - cos * wa) / den;
      if (t > .02 && s > .02 && t < 100) samples[n++] = t;
    }
    if (n >= 1) {
      Arrays.sort(samples, 0, n);
      double t = samples[n / 2];
      return new double[] {Math.max(.04, t * .36), t * 2.35};
    }
    return a.metric ? new double[] {.18, 7.5} : new double[] {.18, 9.0};
  }

  static byte[] census(View a) {
    byte[] out = new byte[a.n];
    int w = a.w;
    int[] off = {-2 * w - 2, -2 * w, -2 * w + 2, -2, 2, 2 * w - 2, 2 * w, 2 * w + 2};
    for (int y = 2; y < a.h - 2; y++)
      for (int x = 2; x < w - 2; x++) {
        int i = y * w + x, v = a.gray[i] & 255, q = 0;
        for (int j : off) q = (q << 1) | ((a.gray[i + j] & 255) > v ? 1 : 0);
        out[i] = (byte) q;
      }
    return out;
  }

  static final class Warp {
    final View b;
    final double[] hx, hy, hz, t = new double[3];
    final byte[] census;

    Warp(View a, View b) {
      this.b = b;
      census = census(b);
      hx = new double[3];
      hy = new double[3];
      hz = new double[3];
      double[] dc = {a.c[0] - b.c[0], a.c[1] - b.c[1], a.c[2] - b.c[2]};
      for (int j = 0; j < 3; j++) {
        hx[j] = dot(b.r, 3 * j, a.r, 0) / a.k[0];
        hy[j] = dot(b.r, 3 * j, a.r, 3) / a.k[1];
        hz[j] = dot(b.r, 3 * j, a.r, 6) - hx[j] * a.k[2] - hy[j] * a.k[3];
        t[j] = dot(b.r, 3 * j, dc, 0);
      }
    }

    void costs(View a, byte[] ca, double inv, byte[] best) {
      for (int y = 2; y < a.h - 2; y++) {
        double X = hy[0] * y + hz[0] + t[0] * inv + 2 * hx[0],
            Y = hy[1] * y + hz[1] + t[1] * inv + 2 * hx[1],
            Z = hy[2] * y + hz[2] + t[2] * inv + 2 * hx[2];
        for (int x = 2; x < a.w - 2; x++, X += hx[0], Y += hx[1], Z += hx[2]) {
          if (Z <= 0) continue;
          double u = b.k[0] * X / Z + b.k[2], v = b.k[1] * Y / Z + b.k[3];
          if (u < 2 || v < 2 || u > b.w - 3 || v > b.h - 3) continue;
          int i = y * a.w + x, bu = (int) u, bv = (int) v, j = bu + bv * b.w;
          double dx = u - bu, dy = v - bv;
          double g =
              (1 - dy) * ((1 - dx) * (b.gray[j] & 255) + dx * (b.gray[j + 1] & 255))
                  + dy * ((1 - dx) * (b.gray[j + b.w] & 255) + dx * (b.gray[j + b.w + 1] & 255));
          int cj = (int) (u + .5) + (int) (v + .5) * b.w;
          int cost =
              (int) (1.7 * Math.min(48, Math.abs((a.gray[i] & 255) - g)))
                  + Integer.bitCount((ca[i] ^ census[cj]) & 255) * 5;
          if (cost < (best[i] & 255)) best[i] = (byte) cost;
        }
      }
    }
  }

  static int estimate(View a, List<View> all, boolean detail, Tick tick) throws Exception {
    // Estimated camera depth must not constrain the photographic matcher’s range or neighbours.
    List<View> nearby = neighbors(a, all, 7, true);
    if (nearby.isEmpty()) return 0;
    double[] range = range(a, nearby);
    double low = 1 / range[1], high = 1 / range[0];
    if (!(low > 0 && high > low)) return 0;
    // Use the two best-separated viewpoints with good overlap, favouring opposing baselines where
    // possible.
    View b = nearby.get(0), b2 = null;
    double best = -1e9;
    double[] d = {b.c[0] - a.c[0], b.c[1] - a.c[1], b.c[2] - a.c[2]};
    for (int j = 1; j < nearby.size(); j++) {
      View t = nearby.get(j);
      double[] e = {t.c[0] - a.c[0], t.c[1] - a.c[1], t.c[2] - a.c[2]};
      double score =
          -dot(d, 0, e, 0) / (Math.sqrt(dot(d, 0, d, 0) * dot(e, 0, e, 0)) + 1e-10) - j * .13;
      if (score > best) {
        best = score;
        b2 = t;
      }
    }
    Warp one = new Warp(a, b), two = b2 == null ? null : new Warp(a, b2);
    int w = a.w, h = a.h, n = a.n, planes = detail ? 86 : 64;
    byte[] ca = census(a),
        pix = new byte[n],
        pix2 = two == null ? null : new byte[n],
        cost = new byte[n * planes];
    Arrays.fill(cost, (byte) 255);
    int[] box = new int[(w + 1) * (h + 1)];
    int stride = w + 1;
    double step = (high - low) / (planes - 1);
    for (int p = 0; p < planes; p++) {
      if ((p & 3) == 0) tick.run();
      double inv = low + p * step;
      Arrays.fill(pix, (byte) 255);
      one.costs(a, ca, inv, pix);
      if (two != null) {
        Arrays.fill(pix2, (byte) 255);
        two.costs(a, ca, inv, pix2);
        for (int i = 0; i < n; i++) {
          int g = pix[i] & 255, j = pix2[i] & 255;
          // Smaller of two costs survives partial occlusion; separated, independently
          // built depth maps must still corroborate this candidate after the sweep.
          pix[i] = (byte) (g == 255 ? j : j == 255 ? g : Math.min(g, j) + (Math.abs(g - j) >> 2));
        }
      }
      for (int y = 0; y < h; y++) {
        int r = 0, ii = (y + 1) * stride + 1, pr = ii - stride;
        for (int x = 0; x < w; x++) {
          r += pix[y * w + x] & 255;
          box[ii + x] = box[pr + x] + r;
        }
      }
      int plane = p * n, rad = 2;
      for (int y = rad + 1; y < h - rad - 1; y++)
        for (int x = rad + 1; x < w - rad - 1; x++) {
          int i = y * w + x;
          if ((pix[i] & 255) == 255) continue;
          int a0 = (y - rad) * stride + x - rad, a1 = a0 + 5, b0 = a0 + 5 * stride, b1 = b0 + 5;
          cost[plane + i] = (byte) ((box[b1] - box[b0] - box[a1] + box[a0] + 12) / 25);
        }
    }
    int count = 0;
    for (int y = 3; y < h - 3; y++)
      for (int x = 3; x < w - 3; x++) {
        int i = y * w + x;
        if (a.support[i] == SENSOR) continue;
        int gr =
            Math.abs((a.gray[i + 2] & 255) - (a.gray[i - 2] & 255))
                + Math.abs((a.gray[i + 2 * w] & 255) - (a.gray[i - 2 * w] & 255))
                + Math.abs((a.gray[i - 2 * w - 2] & 255) - (a.gray[i + 2 * w + 2] & 255));
        if (gr < 10) continue;
        int opt = 0, min = 255, second = 255;
        for (int p = 0; p < planes; p++) {
          int c = cost[p * n + i] & 255;
          if (c < min) {
            min = c;
            opt = p;
          }
        }
        if (opt == 0 || opt == planes - 1 || min > 49) continue;
        for (int p = 0; p < planes; p++)
          if (Math.abs(p - opt) > Math.max(3, planes / 18))
            second = Math.min(second, cost[p * n + i] & 255);
        if (second < min + Math.max(3, min / 9)) continue;
        int l = cost[(opt - 1) * n + i] & 255, r = cost[(opt + 1) * n + i] & 255;
        double frac = .5 * (l - r) / Math.max(1, l + r - 2 * min);
        frac = Math.max(-.5, Math.min(.5, frac));
        a.z[i] = (float) (1. / (low + (opt + frac) * step));
        a.support[i] = STEREO;
        count++;
      }
    return count;
  }
}
