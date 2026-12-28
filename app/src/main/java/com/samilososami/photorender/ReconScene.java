package com.samilososami.photorender;

import java.util.*;

/**
 * Small pinhole images. Pixel centres have integer coordinates; axially measured Z, not slant
 * range.
 */
final class ReconScene {
  static final int SENSOR = 3, STEREO = 2, NEURAL = 1, SMOOTHED = 4;

  static boolean independent(int support) {
    return support == SENSOR || support == STEREO;
  }

  static int fusionWeight(int support) {
    return support == SENSOR ? 5 : support == STEREO ? 3 : support == SMOOTHED ? 2 : 1;
  }

  static int depthSupport(String source) {
    return source.isEmpty() || "arcore-raw".equals(source) || "physical".equals(source)
        ? SENSOR
        : SMOOTHED;
  }

  interface Tick {
    void run() throws Exception;
  }

  static final class View {
    final String id;
    final int w, h, n;
    final int[] rgb;
    final byte[] gray, support;
    final float[] z;
    final double[] k; // fx fy cx cy in THIS raster
    double[] r, c; // world-to-OpenCV-camera rotation, centre in world
    float[] featureDepth; // independent projected 3D feature depths (sparse)
    double[] target;
    boolean metric;
    String depthSource = "";

    View(String id, int w, int h, int[] rgb, double[] k) {
      this.id = id;
      this.w = w;
      this.h = h;
      this.n = w * h;
      this.rgb = rgb;
      this.k = k;
      gray = new byte[n];
      support = new byte[n];
      z = new float[n];
      for (int i = 0; i < n; i++) {
        int p = rgb[i];
        gray[i] = (byte) ((77 * (p >> 16 & 255) + 150 * (p >> 8 & 255) + 29 * (p & 255)) >> 8);
      }
    }

    void ar(double[] p) {
      r = new double[] {p[0], p[1], p[2], -p[4], -p[5], -p[6], -p[8], -p[9], -p[10]};
      c = new double[] {p[12], p[13], p[14]};
      metric = true;
    }

    void setRt(double[] R, double[] t) {
      r = R.clone();
      c = new double[3];
      for (int i = 0; i < 3; i++) c[i] = -(r[i] * t[0] + r[3 + i] * t[1] + r[6 + i] * t[2]);
    }

    void world(double u, double v, double d, double[] xyz) {
      double x = (u - k[2]) / k[0] * d, y = (v - k[3]) / k[1] * d;
      xyz[0] = c[0] + r[0] * x + r[3] * y + r[6] * d;
      xyz[1] = c[1] + r[1] * x + r[4] * y + r[7] * d;
      xyz[2] = c[2] + r[2] * x + r[5] * y + r[8] * d;
    }

    void project(double[] xyz, double[] uvz) {
      double x = xyz[0] - c[0], y = xyz[1] - c[1], z0 = xyz[2] - c[2];
      double d = r[6] * x + r[7] * y + r[8] * z0;
      uvz[0] = k[0] * (r[0] * x + r[1] * y + r[2] * z0) / d + k[2];
      uvz[1] = k[1] * (r[3] * x + r[4] * y + r[5] * z0) / d + k[3];
      uvz[2] = d;
    }

    int index(double u, double v) {
      if (!(u >= -.5 && v >= -.5 && u < w - .5 && v < h - .5)) return -1;
      return (int) (u + .5) + (int) (v + .5) * w;
    }

    int valid(int min) {
      int n = 0;
      for (byte b : support) if (b >= min) n++;
      return n;
    }

    double typicalDepth() {
      float[] a = new float[(n + 6) / 7 + 1];
      int m = 0;
      for (int i = 0; i < n; i += 7) if (support[i] >= STEREO) a[m++] = z[i];
      if (m < 8 && featureDepth != null)
        for (int i = 0; i < n && m < a.length; i++)
          if (featureDepth[i] > 0) a[m++] = featureDepth[i];
      if (m < 8) return 0;
      Arrays.sort(a, 0, m);
      return a[m / 2];
    }

    void feature(double[] xyz) {
      if (r == null) return;
      double[] q = new double[3];
      project(xyz, q);
      int i = index(q[0], q[1]);
      if (i < 0 || !(q[2] > .01 && q[2] < 1000)) return;
      if (featureDepth == null) featureDepth = new float[n];
      if (featureDepth[i] == 0 || q[2] < featureDepth[i]) featureDepth[i] = (float) q[2];
    }
  }

  /** Small caps retain the beginning, both sides and end of the sequence, not just its start. */
  static int[] spread(int n) {
    int[] order = new int[n], distance = new int[n];
    Arrays.fill(distance, n + 1);
    for (int t = 0; t < n; t++) {
      int best = t == 0 ? n / 2 : 0;
      if (t > 0) for (int j = 1; j < n; j++) if (distance[j] > distance[best]) best = j;
      order[t] = best;
      for (int j = 0; j < n; j++) distance[j] = Math.min(distance[j], Math.abs(j - best));
      distance[best] = -1;
    }
    return order;
  }

  static int requiredPhotoViews(int tested) {
    return tested < 12 ? 3 : Math.max(3, (tested + 3) / 4);
  }

  static double distance(double[] a, double[] b) {
    double x = a[0] - b[0], y = a[1] - b[1], z = a[2] - b[2];
    return Math.sqrt(x * x + y * y + z * z);
  }

  static double dot(double[] a, int i, double[] b, int j) {
    return a[i] * b[j] + a[i + 1] * b[j + 1] + a[i + 2] * b[j + 2];
  }

  static double[] rescale(double[] k, int w0, int h0, int w, int h) {
    double x = (double) w / w0, y = (double) h / h0;
    return new double[] {k[0] * x, k[1] * y, (k[2] + .5) * x - .5, (k[3] + .5) * y - .5};
  }

  static List<View> neighbors(View a, List<View> all, int limit) {
    final double typical = a.typicalDepth(), near = typical > .01 ? typical : (a.metric ? 1.5 : 2.);
    ArrayList<View> out = new ArrayList<>();
    HashMap<View, Double> scores = new HashMap<>();
    double[] xyz = new double[3], uv = new double[3];
    for (View b : all) {
      if (b == a || b.r == null) continue;
      double base = distance(a.c, b.c), angle = dot(a.r, 6, b.r, 6);
      if (base < near * .007 || angle < .25) continue;
      int overlap = 0;
      for (double x : new double[] {.18, .5, .82})
        for (double y : new double[] {.18, .5, .82}) {
          a.world(x * a.w, y * a.h, near, xyz);
          b.project(xyz, uv);
          if (uv[2] > 0 && b.index(uv[0], uv[1]) >= 0) overlap++;
        }
      if (overlap < 2) continue;
      double score =
          (overlap / 9.)
              * (.25 + .75 * angle)
              / (1. + Math.abs(Math.log(Math.max(.0001, base / near) / .12)) * .65);
      scores.put(b, score);
      out.add(b);
    }
    out.sort((x, y) -> Double.compare(scores.get(y), scores.get(x)));
    return out.size() > limit ? out.subList(0, limit) : out;
  }

  static boolean distinctWitness(View a, View b, double[] point) {
    if (distance(a.c, b.c) < (a.metric ? .003 : .0003)) return false;
    double ax = a.c[0] - point[0], ay = a.c[1] - point[1], az = a.c[2] - point[2];
    double bx = b.c[0] - point[0], by = b.c[1] - point[1], bz = b.c[2] - point[2];
    double n1 = ax * ax + ay * ay + az * az, n2 = bx * bx + by * by + bz * bz;
    double cos = (ax * bx + ay * by + az * bz) / Math.sqrt(n1 * n2);
    // Require real angular separation; duplicated capture poses are not distinct depth rays.
    return Double.isFinite(cos) && cos < .999961923;
  }

  private static final class Evidence {
    int agree, free, independentAgree;
    boolean distinct;

    void collect(View a, int i, List<View> near, double[] xyz, double[] uv) {
      agree = free = independentAgree = 0;
      distinct = false;
      boolean inferred = a.support[i] == NEURAL;
      a.world(i % a.w, i / a.w, a.z[i], xyz);
      View firstWitness = null;
      for (View b : near) {
        b.project(xyz, uv);
        if (!(uv[2] > 0)) continue;
        int j = b.index(uv[0], uv[1]);
        if (j < 0 || b.support[j] < STEREO) continue;
        double tol =
            inferred
                ? Math.max(a.metric ? .003 : .0005, uv[2] * .010)
                : Math.max(a.metric ? .022 : .004, uv[2] * (a.support[i] == SENSOR ? .06 : .075));
        double diff = b.z[j] - uv[2];
        if (Math.abs(diff) <= tol) {
          agree++;
          if (independent(b.support[j])) {
            independentAgree++;
            if (inferred) {
              if (firstWitness == null) firstWitness = b;
              else if (distinctWitness(firstWitness, b, xyz)) distinct = true;
            }
          }
        } else if (diff > tol * 1.6) free++;
      }
    }

    boolean reject(int kind) {
      return kind == NEURAL && (independentAgree < 2 || !distinct || free > 0)
          || kind == STEREO && independentAgree == 0
          || kind == SMOOTHED && agree == 0
          || agree == 0 && free >= 2
          || free >= 3 && free > 2 * agree;
    }
  }

  /**
   * Validate measured/stereo/estimated depth first, then neural candidates using only retained
   * direct observations. No prediction can count a witness that was rejected by the same run. Each
   * direct mask is computed from an immutable input set, so reciprocal geometric stereo remains
   * valid without a raw depth sensor and view iteration order cannot affect decisions.
   */
  static int[] verify(List<View> views, Tick tick) throws Exception {
    ArrayList<byte[]> keep = new ArrayList<>();
    ArrayList<List<View>> nearby = new ArrayList<>();
    int[] totals = new int[5];
    Evidence e = new Evidence();
    double[] xyz = new double[3], uv = new double[3];

    // Phase 1: assess the direct measurements simultaneously. Also reject contradictory
    // tentative neural samples conservatively against the original observations. This is
    // a veto only; surviving neural candidates are NOT yet independently verified.
    for (View a : views) {
      tick.run();
      byte[] valid = a.support.clone();
      keep.add(valid);
      List<View> near = neighbors(a, views, 8);
      nearby.add(near);
      for (int i = 0; i < a.n; i++) {
        if ((i & 4095) == 0) tick.run();
        if (a.support[i] == 0) continue;
        e.collect(a, i, near, xyz, uv);
        if (e.reject(a.support[i])) valid[i] = 0;
      }
    }
    for (int k = 0; k < views.size(); k++)
      System.arraycopy(keep.get(k), 0, views.get(k).support, 0, views.get(k).n);

    // Phase 2: count evidence only from the retained support masks. Positive neural
    // admission now requires two independently retained, distinct viewing directions.
    // Reuse the same neighbour set; removing evidence cannot introduce a new witness.
    for (int k = 0; k < views.size(); k++) {
      tick.run();
      View a = views.get(k);
      List<View> near = nearby.get(k);
      for (int i = 0; i < a.n; i++) {
        if ((i & 4095) == 0) tick.run();
        int kind = a.support[i];
        if (kind == 0) continue;
        e.collect(a, i, near, xyz, uv);
        if (kind == NEURAL && e.reject(kind)) {
          a.support[i] = 0;
          continue;
        }
        totals[kind]++;
        if (e.agree > 0) totals[0]++;
      }
    }
    return totals;
  }
}
