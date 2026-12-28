package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.io.*;
import java.util.*;
import org.opencv.calib3d.Calib3d;
import org.opencv.core.*;
import org.opencv.features2d.SIFT;

/**
 * Conservative incremental photo registration. One observed two-view translation fixes the
 * arbitrary unit; all other cameras must resect against triangulated shared 3D features.
 */
final class ReconSfm implements AutoCloseable {
  interface Status {
    void step(int n, String label) throws Exception;
  }

  static final class Pool implements AutoCloseable {
    final ArrayList<Mat> mats = new ArrayList<>();

    <T extends Mat> T hold(T m) {
      mats.add(m);
      return m;
    }

    Mat mat() {
      return hold(new Mat());
    }

    public void close() {
      for (Mat m : mats) m.release();
      mats.clear();
    }
  }

  static final class F {
    final View v;
    final Mat desc;
    final Point[] xy;
    final double[][] map;
    final double focal;

    F(View view, Mat d, Point[] p, double f) {
      v = view;
      desc = d;
      xy = p;
      map = new double[p.length][];
      focal = f;
    }
  }

  static final class Pair {
    int[] a, b;
    int n;

    Pair(int n) {
      a = new int[n];
      b = new int[n];
    }
  }

  final ArrayList<F> frames = new ArrayList<>();
  final SIFT sift;
  final HashMap<Long, Pair> cache = new HashMap<>();

  ReconSfm(boolean detail) {
    this(detail, Math.min(4, Runtime.getRuntime().availableProcessors()));
  }

  ReconSfm(boolean detail, int threads) {
    Core.setNumThreads(Math.max(1, Math.min(4, threads)));
    Core.setRNGSeed(67429);
    sift = SIFT.create(detail ? 1700 : 1150, 3, .019, 10, 1.4);
  }

  void add(View v, int w, int h, byte[] gray) {
    try (Pool p = new Pool()) {
      Mat im = p.hold(new Mat(h, w, CvType.CV_8U)), mask = p.mat(), desc = new Mat();
      im.put(0, 0, gray);
      MatOfKeyPoint kp = p.hold(new MatOfKeyPoint());
      sift.detectAndCompute(im, mask, kp, desc);
      KeyPoint[] k = kp.toArray();
      Point[] xy = new Point[k.length];
      double[] K = rescale(v.k, v.w, v.h, w, h);
      for (int j = 0; j < xy.length; j++)
        xy[j] = new Point((k[j].pt.x - K[2]) / K[0], (k[j].pt.y - K[3]) / K[1]);
      frames.add(new F(v, desc, xy, (K[0] + K[1]) * .5));
    }
  }

  Pair match(int ai, int bi) {
    long key = (((long) ai) << 32) | (bi & 0xffffffffL);
    Pair saved = cache.get(key);
    if (saved != null) return saved;
    F a = frames.get(ai), b = frames.get(bi);
    int m = a.xy.length, n = b.xy.length;
    Pair ab = new Pair(m), ba = new Pair(m);
    if (m >= 5 && n >= 5)
      try (Pool p = new Pool()) {
        Mat dist = p.mat(), idx = p.mat(), distB = p.mat(), idxB = p.mat();
        Core.batchDistance(a.desc, b.desc, dist, CvType.CV_32F, idx, Core.NORM_L2SQR, 2);
        Core.batchDistance(b.desc, a.desc, distB, CvType.CV_32F, idxB, Core.NORM_L2SQR, 2);
        float[] da = new float[m * 2], db = new float[n * 2];
        int[] ia = new int[m * 2], ib = new int[n * 2];
        dist.get(0, 0, da);
        idx.get(0, 0, ia);
        distB.get(0, 0, db);
        idxB.get(0, 0, ib);
        for (int i = 0; i < m; i++) {
          int j = ia[i * 2];
          if (j < 0 || j >= n || ib[j * 2] != i) continue;
          if (da[2 * i] > .665 * da[2 * i + 1]
              || db[2 * j] > .74 * db[2 * j + 1]
              || da[2 * i] > 188000) continue;
          ab.a[ab.n] = i;
          ab.b[ab.n++] = j;
          ba.a[ba.n] = j;
          ba.b[ba.n++] = i;
        }
      }
    // Keep only used entries, not descriptor-sized arrays for every edge.
    ab.a = Arrays.copyOf(ab.a, ab.n);
    ab.b = Arrays.copyOf(ab.b, ab.n);
    ba.a = Arrays.copyOf(ba.a, ba.n);
    ba.b = Arrays.copyOf(ba.b, ba.n);
    cache.put(key, ab);
    cache.put((((long) bi) << 32) | (ai & 0xffffffffL), ba);
    return ab;
  }

  static double[] ray(F f, int idx) {
    Point p = f.xy[idx];
    double[] r = f.v.r;
    double b = 1. / Math.sqrt(p.x * p.x + p.y * p.y + 1);
    return new double[] {
      b * (r[0] * p.x + r[3] * p.y + r[6]),
      b * (r[1] * p.x + r[4] * p.y + r[7]),
      b * (r[2] * p.x + r[5] * p.y + r[8])
    };
  }

  static double residual(F f, int idx, double[] xyz) {
    double[] r = f.v.r, c = f.v.c;
    double x = xyz[0] - c[0],
        y = xyz[1] - c[1],
        z = xyz[2] - c[2],
        d = r[6] * x + r[7] * y + r[8] * z;
    if (d <= .005) return 1e5;
    double u = (r[0] * x + r[1] * y + r[2] * z) / d - f.xy[idx].x,
        v = (r[3] * x + r[4] * y + r[5] * z) / d - f.xy[idx].y;
    return Math.sqrt(u * u + v * v) * f.focal;
  }

  static double[] triangulate(F a, int i, F b, int j) {
    double[] va = ray(a, i), vb = ray(b, j);
    double cos = dot(va, 0, vb, 0), den = 1 - cos * cos;
    if (cos < 0 || den < .00023) return null;
    double[] w = {a.v.c[0] - b.v.c[0], a.v.c[1] - b.v.c[1], a.v.c[2] - b.v.c[2]};
    double wa = dot(w, 0, va, 0),
        wb = dot(w, 0, vb, 0),
        t = (cos * wb - wa) / den,
        s = (wb - cos * wa) / den;
    if (!(t > .005 && s > .005 && t < 300 && s < 300)) return null;
    double[] xyz = new double[3];
    for (int k = 0; k < 3; k++) xyz[k] = .5 * (a.v.c[k] + t * va[k] + b.v.c[k] + s * vb[k]);
    return residual(a, i, xyz) < 2.8 && residual(b, j, xyz) < 2.8 ? xyz : null;
  }

  static class Seed {
    int i, j;
    double score;
    double[] R, t;
    Pair inlier;
  }

  static int occupied(F f, Pair in) {
    int[] bins = new int[36];
    for (int k = 0; k < in.n; k++) {
      Point p = f.xy[in.a[k]];
      int ix = (int) ((p.x * f.v.k[0] + f.v.k[2]) * 6 / f.v.w),
          iy = (int) ((p.y * f.v.k[1] + f.v.k[3]) * 6 / f.v.h);
      if (ix >= 0 && iy >= 0 && ix < 6 && iy < 6) bins[ix + 6 * iy]++;
    }
    int n = 0;
    for (int x : bins) if (x >= 2) n++;
    return n;
  }

  Seed attempt(int i, int j, Pair pair) {
    if (pair.n < 27) return null;
    F a = frames.get(i), b = frames.get(j);
    Point[] pa = new Point[pair.n], pb = new Point[pair.n];
    for (int k = 0; k < pair.n; k++) {
      pa[k] = a.xy[pair.a[k]];
      pb[k] = b.xy[pair.b[k]];
    }
    try (Pool pool = new Pool()) {
      MatOfPoint2f x = pool.hold(new MatOfPoint2f(pa)), y = pool.hold(new MatOfPoint2f(pb));
      Mat mask = pool.mat(), rt = pool.mat(), t = pool.mat();
      Mat K = pool.hold(Mat.eye(3, 3, CvType.CV_64F));
      double px = (a.focal + b.focal) * .5;
      Mat E =
          pool.hold(Calib3d.findEssentialMat(x, y, K, Calib3d.RANSAC, .999, 1.55 / px, 1000, mask));
      if (E.rows() != 3 || E.cols() != 3) return null;
      int n = Calib3d.recoverPose(E, x, y, rt, t, 1.0, new Point(0, 0), mask);
      if (n < 22 || n < pair.n * .38) return null;
      Mat hmask = pool.mat(),
          H = pool.hold(Calib3d.findHomography(x, y, Calib3d.RANSAC, 2.1 / px, hmask, 700, .995));
      if (!H.empty() && Core.countNonZero(hmask) >= .92 * n)
        return null; // planar / rotation-only ambiguity
      double[] R = new double[9], T = new double[3];
      rt.get(0, 0, R);
      t.get(0, 0, T);
      // Put original camera X right, Y up, looking -Z, without inventing motion.
      for (int q = 0; q < 3; q++) {
        R[q * 3 + 1] = -R[q * 3 + 1];
        R[q * 3 + 2] = -R[q * 3 + 2];
        T[q] *= .1;
      }
      a.v.setRt(new double[] {1, 0, 0, 0, -1, 0, 0, 0, -1}, new double[3]);
      b.v.setRt(R, T);
      byte[] m = new byte[pair.n];
      mask.get(0, 0, m);
      Pair in = new Pair(n);
      double[] angle = new double[pair.n];
      for (int k = 0; k < pair.n; k++) {
        if (m[k] == 0) continue;
        int aa = pair.a[k], bb = pair.b[k];
        if (triangulate(a, aa, b, bb) == null) continue;
        in.a[in.n] = aa;
        in.b[in.n] = bb;
        angle[in.n++] = Math.acos(Math.max(-1, Math.min(1, dot(ray(a, aa), 0, ray(b, bb), 0))));
      }
      int cells = occupied(a, in);
      if (in.n < 22 || cells < 4) return null;
      Arrays.sort(angle, 0, in.n);
      if (angle[in.n / 2] < Math.toRadians(1.7)) return null;
      Seed s = new Seed();
      s.i = i;
      s.j = j;
      s.R = R;
      s.t = T;
      s.inlier = in;
      s.score = in.n * Math.min(1, cells / 12.) * Math.min(1, angle[in.n / 2] / .08);
      return s;
    } catch (CvException e) {
      return null;
    } finally {
      a.v.r = null;
      a.v.c = null;
      b.v.r = null;
      b.v.c = null;
    }
  }

  static void link(F a, F b, Pair matched) {
    for (int q = 0; q < matched.n; q++) {
      int ia = matched.a[q], ib = matched.b[q];
      double[] pa = a.map[ia], pb = b.map[ib];
      if (pa != null && pb == null && residual(b, ib, pa) < 2.6) {
        b.map[ib] = pa;
        continue;
      }
      if (pb != null && pa == null && residual(a, ia, pb) < 2.6) {
        a.map[ia] = pb;
        continue;
      }
      if (pa != null || pb != null) continue;
      double[] pos = triangulate(a, ia, b, ib);
      if (pos != null) {
        a.map[ia] = pos;
        b.map[ib] = pos;
      }
    }
  }

  int nearDist(int a, int b) {
    int d = Math.abs(a - b);
    return Math.min(d, frames.size() - d);
  }

  boolean resect(int idx, ArrayList<Integer> regs) {
    F f = frames.get(idx);
    ArrayList<Integer> ordered = new ArrayList<>(regs);
    ordered.sort(Comparator.comparingInt(i -> nearDist(i, idx)));
    HashSet<Integer> usedIds = new HashSet<>();
    Set<double[]> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    ArrayList<Point3> points = new ArrayList<>();
    ArrayList<Point> pixels = new ArrayList<>();
    ArrayList<Integer> features = new ArrayList<>();
    ArrayList<double[]> origins = new ArrayList<>();
    int count = Math.min(4, ordered.size());
    for (int k = 0; k < count; k++) {
      int ai = ordered.get(k);
      F a = frames.get(ai);
      Pair m = match(ai, idx);
      for (int j = 0; j < m.n; j++) {
        int ia = m.a[j], ib = m.b[j];
        double[] world = a.map[ia];
        if (world == null || usedIds.contains(ib) || seen.contains(world)) continue;
        points.add(new Point3(world[0], world[1], world[2]));
        pixels.add(f.xy[ib]);
        features.add(ib);
        origins.add(world);
        usedIds.add(ib);
        seen.add(world);
      }
    }
    if (points.size() < 16) return false;
    try (Pool p = new Pool()) {
      MatOfPoint3f xyz = p.hold(new MatOfPoint3f());
      xyz.fromList(points);
      MatOfPoint2f xy = p.hold(new MatOfPoint2f());
      xy.fromList(pixels);
      Mat K = p.hold(Mat.eye(3, 3, CvType.CV_64F)),
          rv = p.mat(),
          tv = p.mat(),
          in = p.mat(),
          rot = p.mat();
      MatOfDouble dist = p.hold(new MatOfDouble());
      boolean ok =
          Calib3d.solvePnPRansac(
              xyz,
              xy,
              K,
              dist,
              rv,
              tv,
              false,
              350,
              (float) (2.7 / f.focal),
              .999,
              in,
              Calib3d.SOLVEPNP_EPNP);
      if (!ok || in.rows() < 15 || in.rows() < points.size() * .48) return false;
      int[] ids = new int[in.rows()];
      in.get(0, 0, ids);
      ArrayList<Point3> good3 = new ArrayList<>();
      ArrayList<Point> good2 = new ArrayList<>();
      for (int j : ids) {
        good3.add(points.get(j));
        good2.add(pixels.get(j));
      }
      MatOfPoint3f g3 = p.hold(new MatOfPoint3f());
      g3.fromList(good3);
      MatOfPoint2f g2 = p.hold(new MatOfPoint2f());
      g2.fromList(good2);
      Calib3d.solvePnPRefineLM(g3, g2, K, dist, rv, tv);
      Calib3d.Rodrigues(rv, rot);
      double[] rr = new double[9], tt = new double[3];
      rot.get(0, 0, rr);
      tv.get(0, 0, tt);
      f.v.setRt(rr, tt);
      double[] err = new double[ids.length];
      Pair coverage = new Pair(ids.length);
      for (int j = 0; j < ids.length; j++) {
        int n = ids[j], id = features.get(n);
        coverage.a[coverage.n++] = id;
        err[j] = residual(f, id, origins.get(n));
      }
      Arrays.sort(err);
      if (!(err[err.length / 2] < 1.85) || occupied(f, coverage) < 4) {
        f.v.r = null;
        f.v.c = null;
        return false;
      }
      for (int j : ids) {
        int id = features.get(j);
        if (residual(f, id, origins.get(j)) < 2.8) f.map[id] = origins.get(j);
      }
      for (int k = 0; k < count; k++) {
        int ai = ordered.get(k);
        link(frames.get(ai), f, match(ai, idx));
      }
      return true;
    } catch (CvException e) {
      f.v.r = null;
      f.v.c = null;
      return false;
    }
  }

  int register(Status st, Tick tick) throws Exception {
    int n = frames.size();
    if (n < 3)
      throw new IOException("Photo-only reconstruction needs at least three overlapping views.");
    ArrayList<int[]> shortList = new ArrayList<>();
    // Evaluate candidate baselines distributed over the sequence; adjacency is a heuristic,
    // never used to assign a pose. Include wraparound for a closed orbit and wider candidates.
    for (int i = 0; i < n; i += Math.max(1, n / 13)) {
      tick.run();
      for (int delta : new int[] {1, 2, 3, 5}) {
        int j = (i + delta) % n;
        if (i == j) continue;
        Pair p = match(i, j);
        if (p.n >= 27) shortList.add(new int[] {i, j, p.n});
      }
    }
    shortList.sort((a, b) -> Integer.compare(b[2], a[2]));
    Seed best = null;
    for (int t = 0; t < Math.min(18, shortList.size()); t++) {
      tick.run();
      int[] s = shortList.get(t);
      Seed seed = attempt(s[0], s[1], match(s[0], s[1]));
      if (seed != null && (best == null || seed.score > best.score)) best = seed;
    }
    if (best == null)
      throw new IOException(
          "No reliable stereo baseline. Walk sideways around a textured, stationary subject;"
              + " rotating in one spot or using duplicate photos cannot recover depth.");
    F a = frames.get(best.i), b = frames.get(best.j);
    a.v.setRt(new double[] {1, 0, 0, 0, -1, 0, 0, 0, -1}, new double[3]);
    b.v.setRt(best.R, best.t);
    link(a, b, best.inlier);
    ArrayList<Integer> regs = new ArrayList<>(Arrays.asList(best.i, best.j));
    int[] tries = new int[n];
    for (int round = 0; round < 3; round++) {
      int before = regs.size();
      boolean changed = true;
      while (changed && regs.size() < n) {
        changed = false;
        ArrayList<Integer> remaining = new ArrayList<>();
        for (int i = 0; i < n; i++)
          if (frames.get(i).v.r == null && tries[i] < round + 1) remaining.add(i);
        remaining.sort(
            Comparator.comparingInt(
                i -> {
                  int d = n;
                  for (int j : regs) d = Math.min(d, nearDist(i, j));
                  return d;
                }));
        for (int i : remaining) {
          tick.run();
          tries[i]++;
          if (resect(i, regs)) {
            regs.add(i);
            st.step(regs.size(), "Registering photo " + regs.size() + " / " + n);
            changed = true;
            break;
          }
        }
      }
      if (regs.size() == before) break;
    }
    return verifyRegistered(frames, regs, tick);
  }

  /**
   * Close the registration gate over the surviving cameras. A rejected camera must not count
   * as a third observation or authorize sparse depth in the retained model.
   */
  static int verifyRegistered(List<F> frames, List<Integer> regs, Tick tick) throws Exception {
    int n = frames.size();
    ArrayList<Integer> verified = new ArrayList<>(regs);
    ArrayList<Pair> supports = new ArrayList<>();
    while (true) {
      // All decisions in a pass see the same immutable set of provisional cameras.
      IdentityHashMap<double[], Integer> tracks = new IdentityHashMap<>();
      for (int id : verified) {
        tick.run();
        F f = frames.get(id);
        Set<double[]> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int j = 0; j < f.map.length; j++) {
          double[] pos = f.map[j];
          if (pos != null && residual(f, j, pos) <= 2.65 && seen.add(pos))
            tracks.put(pos, tracks.getOrDefault(pos, 0) + 1);
        }
      }
      ArrayList<Integer> next = new ArrayList<>();
      supports.clear();
      for (int id : verified) {
        tick.run();
        F f = frames.get(id);
        Pair shared = new Pair(f.map.length);
        Set<double[]> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int j = 0; j < f.map.length; j++) {
          double[] pos = f.map[j];
          if (pos == null
              || tracks.getOrDefault(pos, 0) < 3
              || residual(f, j, pos) > 2.65
              || !seen.add(pos)) continue;
          shared.a[shared.n++] = j;
        }
        if (shared.n >= 12 && occupied(f, shared) >= 3) {
          next.add(id);
          supports.add(shared);
        }
      }
      // Every nonterminal pass strictly shrinks the set; no more than regs.size()+1 passes.
      if (next.size() == verified.size()) break;
      HashSet<Integer> keep = new HashSet<>(next);
      for (int id : verified)
        if (!keep.contains(id)) {
          F f = frames.get(id);
          f.v.r = null;
          f.v.c = null;
          f.v.featureDepth = null;
        }
      verified = next;
    }
    int need = requiredPhotoViews(n);
    if (verified.size() < need)
      throw new IOException(
          "Only "
              + verified.size()
              + " of "
              + n
              + " tested photo views passed independent registration ("
              + need
              + " needed). Repeated patterns, blank surfaces and little overlap can look like the"
              + " wrong viewpoint. Use tracked capture or add views of distinct, stationary"
              + " details.");
    for (int i = 0; i < verified.size(); i++) {
      tick.run();
      F f = frames.get(verified.get(i));
      Pair shared = supports.get(i);
      for (int j = 0; j < shared.n; j++) f.v.feature(f.map[shared.a[j]]);
    }
    return verified.size();
  }

  public void close() {
    for (F f : frames) f.desc.release();
    frames.clear();
    cache.clear();
    sift.clear();
  }
}
