package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.util.Arrays;
import java.util.Random;

/**
 * Learned depth is admitted only as a constrained completion of independent geometric observations.
 */
final class ReconPrior {
  /**
   * Enclosed-hole guide computed BEFORE inference. A silhouette border cannot support outward
   * extrapolation: evidence must surround this pixel with no open half-plane. Discontinuous local
   * depth or large blank regions intentionally remain unknown.
   */
  static float[] guide(View v) {
    int direct = v.valid(STEREO) - v.valid(SMOOTHED),
        rad = Math.max(3, Math.min(8, v.w / (direct > v.n / 8 ? 43 : 32)));
    float[] guide = new float[v.n];
    int eligible = 0;
    for (int y = rad; y < v.h - rad; y++)
      for (int x = rad; x < v.w - rad; x++) {
        int i = y * v.w + x;
        if (v.support[i] != 0) continue;
        int bits = 0, count = 0;
        double sum = 0, ws = 0;
        float lo = Float.POSITIVE_INFINITY, hi = 0;
        for (int dy = -rad; dy <= rad; dy++)
          for (int dx = -rad; dx <= rad; dx++) {
            int dist = dx * dx + dy * dy;
            if (dist == 0 || dist > rad * rad) continue;
            int j = i + dy * v.w + dx;
            float z =
                independent(v.support[j]) ? v.z[j] : v.featureDepth == null ? 0 : v.featureDepth[j];
            if (z <= 0) continue;
            int ax = Math.abs(dx), ay = Math.abs(dy), sector;
            if (ax * 2 < ay) sector = dy < 0 ? 6 : 2;
            else if (ay * 2 < ax) sector = dx < 0 ? 4 : 0;
            else sector = dy < 0 ? (dx < 0 ? 5 : 7) : (dx < 0 ? 3 : 1);
            bits |= 1 << sector;
            count++;
            double w = 1.0 / (1 + dist);
            sum += w / z;
            ws += w;
            lo = Math.min(lo, z);
            hi = Math.max(hi, z);
          }
        if (count < 6 || Integer.bitCount(bits) < 4 || hi - lo > lo * .076) continue;
        int cycle = bits | (bits << 8);
        boolean enclosed = true;
        for (int b = 0; b < 8; b++)
          if (((cycle >>> b) & 7) == 0) {
            enclosed = false;
            break;
          } // no gap of three adjacent octants
        if (!enclosed) continue;
        guide[i] = (float) (ws / sum);
        eligible++;
      }
    return eligible >= 8 ? guide : null;
  }

  static final class Fit {
    double a, b, lo, hi, err;
    int anchors;
  }

  static Fit fit(View v, float[] pred) {
    int max = 2600, size = 0;
    float[] x = new float[max], y = new float[max];
    int[] bins = new int[16];
    int total = 0;
    for (int i = 0; i < v.n; i++)
      if (independent(v.support[i]) || v.featureDepth != null && v.featureDepth[i] > 0) total++;
    int stride = Math.max(1, (total + max - 1) / max), seen = 0;
    for (int i = 0; i < v.n && size < max; i++) {
      float z = independent(v.support[i]) ? v.z[i] : v.featureDepth == null ? 0 : v.featureDepth[i];
      if (z <= 0) continue;
      if (seen++ % stride != 0 || !Float.isFinite(pred[i])) continue;
      x[size] = pred[i];
      y[size] = 1 / z;
      bins[4 * (i / v.w * 4 / v.h) + (i % v.w * 4 / v.w)]++;
      size++;
    }
    int occupied = 0;
    for (int n : bins) if (n >= 2) occupied++;
    if (size < 32 || occupied < 4) return null;
    float[] sorted = Arrays.copyOf(y, size);
    Arrays.sort(sorted);
    double qlo = sorted[size / 40], qhi = sorted[size - 1 - size / 40];
    if (qhi < qlo * 1.07) return null;
    // Score on 4/5 of the values and retain every fifth sample for an independent residual gate.
    Random rand = new Random(98765);
    double ba = 0, bb = 0, best = 0;
    for (int k = 0; k < 120; k++) {
      int i = rand.nextInt(size), j = rand.nextInt(size);
      if (i % 5 == 0 || j % 5 == 0 || Math.abs(x[j] - x[i]) < 1e-5) continue;
      double a = (y[j] - y[i]) / (x[j] - x[i]);
      if (!(a > 0 && Double.isFinite(a))) continue;
      double b = y[i] - a * x[i], score = 0;
      for (int t = 0; t < size; t += 2) {
        if (t % 5 == 0) continue;
        double e = Math.abs((a * x[t] + b) / y[t] - 1);
        score += Math.max(0, 1 - e / .12);
      }
      if (score > best) {
        best = score;
        ba = a;
        bb = b;
      }
    }
    if (!(ba > 0)) return null;
    for (int ir = 0; ir < 3; ir++) {
      double sw = 0, sx = 0, sy = 0, sxx = 0, sxy = 0;
      int ct = 0;
      for (int t = 0; t < size; t++) {
        if (t % 5 == 0) continue;
        double e = Math.abs((ba * x[t] + bb) / y[t] - 1);
        if (e > .19) continue;
        double w = (1 - e / .19) / (y[t] * y[t]);
        sw += w;
        sx += w * x[t];
        sy += w * y[t];
        sxx += w * x[t] * x[t];
        sxy += w * x[t] * y[t];
        ct++;
      }
      double den = sw * sxx - sx * sx;
      if (ct < size * .31 || den < 1e-9) return null;
      ba = (sw * sxy - sx * sy) / den;
      bb = (sy - ba * sx) / sw;
      if (!(ba > 0)) return null;
    }
    int n = 0;
    for (int t = 0; t < size; t += 5) sorted[n++] = (float) Math.abs((ba * x[t] + bb) / y[t] - 1);
    Arrays.sort(sorted, 0, n);
    if (n < 7 || sorted[n / 2] > .105 || sorted[n * 4 / 5] > .23) return null;
    Fit fit = new Fit();
    fit.a = ba;
    fit.b = bb;
    fit.lo = qlo * .89;
    fit.hi = qhi * 1.14;
    fit.err = sorted[n / 2];
    fit.anchors = size;
    return fit;
  }

  static int complete(View v, float[] pred, Fit f, float[] guide) {
    int added = 0;
    for (int i = 0; i < v.n; i++) {
      if (v.support[i] != 0) continue;
      if (guide[i] <= 0) continue;
      double d = f.a * pred[i] + f.b;
      if (!(d >= f.lo && d <= f.hi)) continue;
      double z = 1. / d, g = guide[i], delta = z - g;
      if (Math.abs(delta) > g * .038) continue;
      // Keep the accepted learned detail inside the neighbourhood's measured noise envelope.
      v.z[i] = (float) (g + Math.max(-g * .012, Math.min(g * .012, delta)) * .70);
      v.support[i] = NEURAL;
      added++;
    }
    return added;
  }
}
