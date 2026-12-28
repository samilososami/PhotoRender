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
    // ARCore Raw Depth, like automatic depth, is an estimate even when fresh
    // and high confidence. It may be calculated without a hardware sensor.
    // Only controlled reference data have independent measurement privileges.
    return "physical".equals(source) || "synthetic-reference".equals(source)
        ? SENSOR
        : SMOOTHED;
  }

  /** Retained input-depth subdivisions, not stereo/neural observations. */
  static final class DepthCounts {
    int raw, smoothed, unlabeled, physical, synthetic;

    int estimated() {
      return raw + smoothed;
    }

    int measured() {
      return physical + synthetic;
    }
  }

  static DepthCounts depthCounts(List<View> views) {
    DepthCounts out = new DepthCounts();
    for (View v : views)
      for (byte b : v.support) {
        if (b == SENSOR) {
          if ("physical".equals(v.depthSource)) out.physical++;
          else if ("synthetic-reference".equals(v.depthSource)) out.synthetic++;
        } else if (b == SMOOTHED) {
          if ("arcore-raw".equals(v.depthSource)) out.raw++;
          else {
            out.smoothed++;
            if (!"arcore-automatic".equals(v.depthSource)) out.unlabeled++;
          }
        }
      }
    return out;
  }

  /**
   * Only native camera captures carry a display-relative rotation. Do not coerce JSON
   * strings, booleans or other labels, and do not infer gravity from an imported image.
   */
  static int photoDisplayRotation(Object source, Object rotation) {
    if (!("camera-photo".equals(source) || "camera-tracked".equals(source))
        || !(rotation instanceof Number)) return 0;
    double degrees = ((Number) rotation).doubleValue();
    return degrees == 90 || degrees == 180 || degrees == 270 ? (int) degrees : 0;
  }

  private static double[] displayAxes(int degrees) {
    switch (degrees) {
      case 90: return new double[] {0, 1};
      case 180: return new double[] {-1, 0};
      case 270: return new double[] {0, -1};
      default: return new double[] {1, 0};
    }
  }

  /**
   * Change only the global SfM reference basis. Display rotation is clockwise in the
   * raw raster (Y down), hence clockwise around the seed's world Z (Y up). Coordinates
   * C become Q C, and world-to-camera R becomes R Q^T. Intrinsics and feature-depth
   * scalars remain unchanged. The original seed need not survive the final gate.
   */
  static void orientPhotoWorld(List<View> views, int degrees) {
    if (degrees != 90 && degrees != 180 && degrees != 270) return;
    double[] axes = displayAxes(degrees);
    double cos = axes[0], sin = axes[1];
    for (View v : views) {
      if (v.r == null || v.c == null || v.metric) continue;
      double x = v.c[0], y = v.c[1];
      v.c[0] = cos * x + sin * y;
      v.c[1] = -sin * x + cos * y;
      for (int i = 0; i < 9; i += 3) {
        x = v.r[i];
        y = v.r[i + 1];
        v.r[i] = cos * x + sin * y;
        v.r[i + 1] = -sin * x + cos * y;
      }
    }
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
    int displayRotation; // Native RGB display clockwise rotation, photo-only SfM seed convention.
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

    double typicalDepth() { return typicalDepth(false); }

    double typicalDepth(boolean independentSearch) {
      float[] a = new float[(n + 6) / 7 + 1];
      int m = 0;
      for (int i = 0; i < n; i += 7)
        if (independentSearch ? independent(support[i]) : support[i] >= STEREO) a[m++] = z[i];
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
    return neighbors(a, all, limit, false);
  }

  static List<View> neighbors(View a, List<View> all, int limit, boolean independentSearch) {
    final double typical = a.typicalDepth(independentSearch), near = typical > .01 ? typical : (a.metric ? 1.5 : 2.);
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
    final View[] agreeingWitnesses = new View[8];
    View witness;
    int witnessIndex;

    void collect(View a, int i, List<View> near, double[] xyz, double[] uv) {
      agree = free = independentAgree = 0;
      distinct = false;
      witness = null;
      witnessIndex = -1;
      boolean inferred = a.support[i] == NEURAL;
      a.world(i % a.w, i / a.w, a.z[i], xyz);
      int witnessCount = 0;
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
          if (estimated(a.support[i])
              && mayWitness(a.support[i], b.support[j])
              && (witness == null || b.support[j] == SENSOR)) {
            witness = b;
            witnessIndex = j;
          }
          if (independent(b.support[j])) {
            independentAgree++;
            if (inferred) {
              // A middle-ranked witness can be close to both ends of a valid separated pair.
              // Test all retained independently agreeing pairs in the bounded neighbour set.
              if (!distinct) {
                for (int w = 0; w < witnessCount; w++)
                  if (distinctWitness(agreeingWitnesses[w], b, xyz)) {
                    distinct = true;
                    break;
                  }
                if (witnessCount < agreeingWitnesses.length)
                  agreeingWitnesses[witnessCount++] = b;
              }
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

  private static boolean estimated(int kind) {
    return kind == STEREO || kind == SMOOTHED;
  }

  private static boolean mayWitness(int source, int other) {
    return source == STEREO ? independent(other) : other >= STEREO;
  }

  private static int matchIndex(View a, int i, View b, double[] xyz, double[] uv) {
    a.world(i % a.w, i / a.w, a.z[i], xyz);
    b.project(xyz, uv);
    if (!(uv[2] > 0)) return -1;
    int j = b.index(uv[0], uv[1]);
    if (j < 0 || !mayWitness(a.support[i], b.support[j])) return -1;
    double tol = Math.max(a.metric ? .022 : .004, uv[2] * .075);
    return Math.abs(b.z[j] - uv[2]) <= tol ? j : -1;
  }

  /**
   * Conservative bounded fallback: stable cores are physically witnessed estimates or reciprocally
   * validated estimated pairs. Growing a candidate only from an already stable witness cannot
   * create an orphan chain. No raw sensor is needed for reciprocal stereo.
   */
  private static void stableSubset(List<View> views, List<List<View>> nearby, Tick tick)
      throws Exception {
    int n = views.size();
    IdentityHashMap<View, Integer> index = new IdentityHashMap<>();
    BitSet[] safe = new BitSet[n], stable = new BitSet[n];
    Evidence e = new Evidence();
    double[] xyz = new double[3], uv = new double[3], back = new double[3], bp = new double[3];
    for (int k = 0; k < n; k++) {
      View a = views.get(k);
      index.put(a, k);
      safe[k] = new BitSet(a.n);
      stable[k] = new BitSet(a.n);
      tick.run();
      for (int i = 0; i < a.n; i++) {
        if ((i & 4095) == 0) tick.run();
        if (!estimated(a.support[i])) continue;
        e.collect(a, i, nearby.get(k), xyz, uv);
        // No unresolved free-space conflict enters the conservative stable subset.
        if (e.free == 0 && !e.reject(a.support[i])) safe[k].set(i);
      }
    }
    for (int k = 0; k < n; k++) {
      View a = views.get(k);
      tick.run();
      int seen = 0;
      for (int i = safe[k].nextSetBit(0); i >= 0; i = safe[k].nextSetBit(i + 1)) {
        if ((seen++ & 2047) == 0) tick.run();
        for (View b : nearby.get(k)) {
          int j = matchIndex(a, i, b, xyz, uv);
          if (j < 0) continue;
          int bi = index.get(b);
          if (b.support[j] == SENSOR) {
            stable[k].set(i);
            break;
          }
          if (!safe[bi].get(j) || !nearby.get(bi).contains(a)) continue;
          if (matchIndex(b, j, a, back, bp) != i) continue;
          // Both estimates have zero contrary evidence and explicitly witness each other.
          stable[k].set(i);
          stable[bi].set(j);
          break;
        }
      }
    }
    for (int pass = 0; pass < 4; pass++) {
      BitSet[] next = new BitSet[n];
      int added = 0;
      for (int k = 0; k < n; k++) {
        tick.run();
        View a = views.get(k);
        next[k] = (BitSet) stable[k].clone();
        int seen = 0;
        for (int i = safe[k].nextSetBit(0); i >= 0; i = safe[k].nextSetBit(i + 1)) {
          if ((seen++ & 2047) == 0) tick.run();
          if (stable[k].get(i)) continue;
          for (View b : nearby.get(k)) {
            int j = matchIndex(a, i, b, xyz, uv);
            if (j < 0) continue;
            if (b.support[j] == SENSOR || stable[index.get(b)].get(j)) {
              next[k].set(i);
              added++;
              break;
            }
          }
        }
      }
      stable = next;
      if (added == 0) break;
    }
    for (int k = 0; k < n; k++) {
      tick.run();
      View a = views.get(k);
      for (int i = 0; i < a.n; i++) {
        if ((i & 4095) == 0) tick.run();
        if (estimated(a.support[i]) && !stable[k].get(i)) a.support[i] = 0;
      }
    }
  }

  /**
   * Validate measured/stereo/estimated depth first, then neural candidates using only retained
   * direct observations. No prediction can count a witness that was rejected by the same run. Each
   * direct mask is computed from an immutable input set, so reciprocal geometric stereo remains
   * valid without a raw depth sensor and view iteration order cannot affect decisions.
   */
  static int[] verify(List<View> views, Tick tick) throws Exception {
    return verify(views, tick, 32);
  }

  // Package-private budget ablation for deterministic host regression tests only.
  static int[] verify(List<View> views, Tick tick, int directPassBudget) throws Exception {
    int maxPasses = Math.max(1, Math.min(32, directPassBudget));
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

    // Monotone orphan-direct closure. Measured physical depth remains
    // governed by the original simultaneous direct decision; only stereo/smoothed estimates
    // can disappear here. Reciprocal stereo remains a valid fixed point without raw depth.
    boolean estimates = false;
    for (View a : views)
      for (byte b : a.support)
        if (b == STEREO || b == SMOOTHED) {
          estimates = true;
          break;
        }
    if (estimates) {
      boolean stable = false;
      // Cache one sufficient retained witness only when there was no free-space conflict.
      // It stays sufficient while the chosen sample remains retained; removal cannot create a
      // new conflict. This avoids reprojecting millions of already-stable estimates on each pass.
      IdentityHashMap<View, Integer> ids = new IdentityHashMap<>();
      int[][] anchor = new int[views.size()][];
      boolean[] active = new boolean[views.size()];
      Runtime heap = Runtime.getRuntime();
      long headroom = heap.maxMemory() - heap.totalMemory() + heap.freeMemory();
      // Cache is an optimization, never a requirement for validation. Leave most heap
      // headroom available for fusion and bound it to 16 MiB even on larger devices.
      long cacheBudget = Math.max(0, Math.min(16L * 1024 * 1024, headroom / 4));
      for (int k = 0; k < views.size(); k++) {
        tick.run();
        View a = views.get(k);
        ids.put(a, k);
        for (byte b : a.support)
          if (estimated(b)) {
            active[k] = true;
            break;
          }
        long bytes = 4L * a.n;
        if (active[k] && bytes <= cacheBudget) {
          anchor[k] = new int[a.n];
          Arrays.fill(anchor[k], -1);
          cacheBudget -= bytes;
        }
      }
      // Current capture bounds are at most 64 views at 256² pixels; 20 bits safely
      // encode a raster index without allocating individual witness objects.
      final int shift = 20, mask = (1 << shift) - 1;
      for (int pass = 0; pass < maxPasses; pass++) {
        int removed = 0;
        for (int k = 0; k < views.size(); k++) {
          tick.run();
          View a = views.get(k);
          List<View> near = nearby.get(k);
          byte[] valid = keep.get(k);
          if (!active[k]) continue;
          System.arraycopy(a.support, 0, valid, 0, a.n);
          for (int i = 0; i < a.n; i++) {
            if ((i & 4095) == 0) tick.run();
            int kind = a.support[i];
            if (!estimated(kind)) continue;
            int code = anchor[k] == null ? -1 : anchor[k][i];
            if (code >= 0) {
              View b = views.get(code >>> shift);
              int j = code & mask;
              if (mayWitness(kind, b.support[j])) continue;
            }
            e.collect(a, i, near, xyz, uv);
            if (e.reject(kind)) {
              valid[i] = 0;
              removed++;
              if (anchor[k] != null) anchor[k][i] = -1;
            } else if (anchor[k] != null) {
              if (e.free == 0
                  && e.witness != null
                  && e.witnessIndex <= mask
                  && ids.get(e.witness) < 2048)
                anchor[k][i] = (ids.get(e.witness) << shift) | e.witnessIndex;
              else anchor[k][i] = -1;
            }
          }
        }
        if (removed == 0) {
          stable = true;
          break;
        }
        for (int k = 0; k < views.size(); k++)
          if (active[k]) System.arraycopy(keep.get(k), 0, views.get(k).support, 0, views.get(k).n);
      }
      if (!stable) stableSubset(views, nearby, tick);
    }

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
