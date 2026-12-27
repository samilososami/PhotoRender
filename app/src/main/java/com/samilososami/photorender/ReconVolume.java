package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.io.*;
import java.util.*;

/**
 * Bounded, projective truncated signed-distance fusion followed by indexed surface nets. Unknown
 * voxels are never treated as interior/exterior; unwitnessed areas stay open.
 */
final class ReconVolume {
  final int nx, ny, nz, n;
  final float vx, ox, oy, oz;
  final float[] sdf;
  final byte[] weight;
  final int[] rgb;
  final int frameCount;
  BitSet directSeen, nearDirect;
  int directVoxels, neuralVoxels;

  /**
   * Freeze the complete observed TSDF before mixing in any inferred data. Neural samples may only
   * support previously unknown neighbouring voxels; direct TSDF and RGB are immutable.
   */
  void freezeDirect() {
    directSeen = new BitSet(n);
    nearDirect = new BitSet(n);
    int layer = nx * ny;
    for (int i = 0; i < n; i++)
      if (weight[i] != 0) {
        directSeen.set(i);
        directVoxels++;
      }
    for (int i = directSeen.nextSetBit(0); i >= 0; i = directSeen.nextSetBit(i + 1)) {
      int x = i % nx, y = i / nx % ny, z = i / layer;
      for (int k = 1; k <= 2; k++) {
        if (x >= k) nearDirect.set(i - k);
        if (x + k < nx) nearDirect.set(i + k);
        if (y >= k) nearDirect.set(i - k * nx);
        if (y + k < ny) nearDirect.set(i + k * nx);
        if (z >= k) nearDirect.set(i - k * layer);
        if (z + k < nz) nearDirect.set(i + k * layer);
      }
    }
  }

  ReconVolume(List<View> vs, boolean detail, boolean object) throws IOException {
    frameCount = vs.size();
    double[][] samples = new double[3][150000];
    int count = 0;
    ArrayList<double[]> targets = new ArrayList<>();
    ArrayList<Double> focus = new ArrayList<>();
    for (View a : vs) {
      double[] p = new double[3];
      if (a.target != null) targets.add(a.target);
      ArrayList<Double> zc = new ArrayList<>();
      for (int y = a.h * 4 / 10; y < a.h * 6 / 10; y += 3)
        for (int x = a.w * 4 / 10; x < a.w * 6 / 10; x += 3) {
          int j = y * a.w + x;
          if (a.support[j] >= STEREO) zc.add((double) a.z[j]);
        }
      if (zc.size() > 4) {
        Collections.sort(zc);
        double zd = zc.get(zc.size() / 2);
        focus.add(zd);
        if (a.target == null) {
          a.world(a.k[2], a.k[3], zd, p);
          targets.add(p.clone());
        }
      }
    }
    double[] target = null;
    double rad = Double.POSITIVE_INFINITY;
    if (object && targets.size() >= 2 && focus.size() >= 2) {
      target = new double[3];
      double[] s = new double[targets.size()];
      for (int k = 0; k < 3; k++) {
        for (int j = 0; j < s.length; j++) s[j] = targets.get(j)[k];
        Arrays.sort(s);
        target[k] = s[s.length / 2];
      }
      Collections.sort(focus);
      double f = focus.get(focus.size() / 2);
      // Axis-aligned crop round the measured target, generous enough to include tall objects.
      // Never impose a volume if users point at inconsistent centres (e.g. digitising a long wall).
      for (int j = 0; j < s.length; j++) s[j] = distance(targets.get(j), target);
      Arrays.sort(s);
      if (s[s.length / 2] < f * .42) rad = Math.max(f * .77, s[s.length * 3 / 4] * 2.2);
      else target = null;
    }
    for (View a : vs) {
      double[] p = new double[3];
      int step =
          Math.max(1, (int) Math.ceil(Math.sqrt((double) a.n * Math.max(1, vs.size()) / 140000)));
      for (int y = 0; y < a.h; y += step)
        for (int x = 0; x < a.w; x += step) {
          int j = x + y * a.w;
          if (a.support[j] < STEREO || count >= samples[0].length) continue;
          a.world(x, y, a.z[j], p);
          if (target != null && distance(p, target) > rad) continue;
          for (int k = 0; k < 3; k++) samples[k][count] = p[k];
          count++;
        }
    }
    if (count < 50)
      throw new IOException(
          "Too little overlapping depth. Move sideways around a textured, stationary subject.");
    double[] lo = new double[3], ext = new double[3];
    double longest = 0;
    for (int k = 0; k < 3; k++) {
      Arrays.sort(samples[k], 0, count);
      int trim = Math.max(0, (int) (count * (object ? .003 : .002)));
      lo[k] = samples[k][trim];
      ext[k] = samples[k][count - 1 - trim] - lo[k];
      longest = Math.max(longest, ext[k]);
    }
    if (!(longest > 0 && longest < 5000))
      throw new IOException("The recovered scene has no stable extent.");
    int maxSide = detail ? 256 : 175;
    long budget = detail ? 3050000L : 1300000L;
    double cell = longest / (maxSide - 9);
    if (vs.get(0).metric) cell = Math.max(cell, detail ? .0018 : .003);
    for (; ; cell *= 1.04) {
      long a = dim(ext[0], cell), b = dim(ext[1], cell), c = dim(ext[2], cell);
      if (a * b * c <= budget) break;
    }
    vx = (float) cell;
    nx = dim(ext[0], cell);
    ny = dim(ext[1], cell);
    nz = dim(ext[2], cell);
    n = nx * ny * nz;
    ox = (float) (lo[0] - 4 * cell);
    oy = (float) (lo[1] - 4 * cell);
    oz = (float) (lo[2] - 4 * cell);
    sdf = new float[n];
    weight = new byte[n];
    rgb = new int[n];
  }

  static int dim(double span, double v) {
    return Math.max(10, (int) Math.ceil(span / v) + 9);
  }

  void integrate(View a, Tick cancel) throws Exception {
    integrate(a, cancel, false);
  }

  void integrate(View a, Tick cancel, boolean neuralOnly) throws Exception {
    // Compute camera coords incrementally along X; no per-voxel matrices or objects.
    double[] r = a.r;
    double dx = ox - a.c[0], dy0 = oy - a.c[1], dz0 = oz - a.c[2];
    double xx = r[0] * vx, xy = r[3] * vx, xz = r[6] * vx;
    double mu = 4 * vx;
    for (int iz = 0; iz < nz; iz++) {
      if ((iz & 7) == 0) cancel.run();
      double dz = dz0 + iz * vx;
      for (int iy = 0; iy < ny; iy++) {
        double dy = dy0 + iy * vx,
            X = r[0] * dx + r[1] * dy + r[2] * dz,
            Y = r[3] * dx + r[4] * dy + r[5] * dz,
            Z = r[6] * dx + r[7] * dy + r[8] * dz;
        int at = nx * (iy + ny * iz);
        for (int ix = 0; ix < nx; ix++, at++, X += xx, Y += xy, Z += xz) {
          if (Z <= 0) continue;
          double u = a.k[0] * X / Z + a.k[2], v = a.k[1] * Y / Z + a.k[3];
          if (u < 0 || v < 0 || u >= a.w - 1 || v >= a.h - 1) continue;
          int x = (int) (u + .5), y = (int) (v + .5), p = x + y * a.w, s = a.support[p];
          if (s == 0 || (s == NEURAL) != neuralOnly) continue;
          if (neuralOnly && (directSeen.get(at) || !nearDirect.get(at))) continue;
          float depth = a.z[p];
          double sd = depth - Z;
          if (sd < -mu || sd > mu * 1.6) continue;
          int i = (int) u + (int) v * a.w;
          // Bilinear subpixel depth only within a continuous observed surface: do not
          // interpolate across occlusion boundaries or paint triangles across a silhouette.
          double edge = Math.max(vx * 2.7, .035 * depth);
          int min = neuralOnly ? NEURAL : STEREO;
          if (a.support[i] >= min
              && a.support[i + 1] >= min
              && a.support[i + a.w] >= min
              && a.support[i + a.w + 1] >= min) {
            double d0 = a.z[i], d1 = a.z[i + 1], d2 = a.z[i + a.w], d3 = a.z[i + a.w + 1];
            if (Math.max(Math.max(d0, d1), Math.max(d2, d3))
                    - Math.min(Math.min(d0, d1), Math.min(d2, d3))
                > edge) continue;
            double ax = u - (int) u, ay = v - (int) v;
            sd = ((1 - ay) * (d0 + (d1 - d0) * ax) + ay * (d2 + (d3 - d2) * ax)) - Z;
          }
          if (sd < -mu || sd > mu) continue;
          int w0 = weight[at] & 255, add = s == SENSOR ? 5 : s == STEREO ? 3 : 1;
          if (neuralOnly && w0 == 0) neuralVoxels++;
          float t = (float) (sd / mu), alpha = add / (float) (w0 + add);
          sdf[at] += alpha * (t - sdf[at]);
          weight[at] = (byte) Math.min(250, w0 + add);
          int old = rgb[at], ne = a.rgb[p];
          int R = avg(old >> 16 & 255, ne >> 16 & 255, alpha),
              G = avg(old >> 8 & 255, ne >> 8 & 255, alpha),
              B = avg(old & 255, ne & 255, alpha);
          rgb[at] = (R << 16) | (G << 8) | B;
        }
      }
    }
  }

  static int avg(int a, int b, float t) {
    return a + Math.round((b - a) * t);
  }

  // corner ordering bit 0 = X offset, bit 1 = Y, bit 2 = Z.
  static final int[] EA = {0, 2, 4, 6, 0, 1, 4, 5, 0, 1, 2, 3},
      EB = {1, 3, 5, 7, 2, 3, 6, 7, 4, 5, 6, 7};

  Mesh surface(Tick cancel) throws Exception {
    int[] index = new int[n];
    Mesh m = new Mesh();
    int layer = nx * ny;
    int[] off = {0, 1, nx, nx + 1, layer, layer + 1, layer + nx, layer + nx + 1};
    for (int z = 0; z < nz - 1; z++) {
      if ((z & 7) == 0) cancel.run();
      for (int y = 0; y < ny - 1; y++)
        for (int x = 0; x < nx - 1; x++) {
          int base = x + y * nx + z * layer, mask = 0, nknown = 0;
          for (int j = 0; j < 8; j++) {
            int i = base + off[j];
            if (weight[i] != 0) {
              nknown++;
              if (sdf[i] < 0) mask |= 1 << j;
            }
          }
          if (nknown != 8 || mask == 0 || mask == 255) continue;
          float px = 0, py = 0, pz = 0, R = 0, G = 0, B = 0;
          int ct = 0;
          for (int j = 0; j < 12; j++) {
            int a = EA[j], b = EB[j], ia = base + off[a], ib = base + off[b];
            if (((mask >> a ^ mask >> b) & 1) == 0) continue;
            float t = sdf[ia] / (sdf[ia] - sdf[ib]), q = 1 - t;
            px += (a & 1) * q + (b & 1) * t;
            py += ((a >> 1) & 1) * q + ((b >> 1) & 1) * t;
            pz += ((a >> 2) & 1) * q + ((b >> 2) & 1) * t;
            int ca = rgb[ia], cb = rgb[ib];
            R += (ca >> 16 & 255) * q + (cb >> 16 & 255) * t;
            G += (ca >> 8 & 255) * q + (cb >> 8 & 255) * t;
            B += (ca & 255) * q + (cb & 255) * t;
            ct++;
          }
          index[base] =
              1
                  + m.vertex(
                      ox + (x + px / ct) * vx,
                      oy + (y + py / ct) * vx,
                      oz + (z + pz / ct) * vx,
                      (Math.round(R / ct) << 16) | (Math.round(G / ct) << 8) | Math.round(B / ct));
        }
    }
    for (int z = 1; z < nz - 1; z++) {
      if ((z & 15) == 0) cancel.run();
      for (int y = 1; y < ny - 1; y++)
        for (int x = 1; x < nx - 1; x++) {
          int i = x + y * nx + z * layer;
          if (index[i] == 0) continue;
          boolean neg = sdf[i] < 0;
          // Each sign-changing primal edge owns exactly one quad; orient toward positive (free)
          // space.
          if (neg != (sdf[i + 1] < 0))
            m.quad(index[i], index[i - nx], index[i - nx - layer], index[i - layer], neg);
          if (neg != (sdf[i + nx] < 0))
            m.quad(index[i], index[i - layer], index[i - layer - 1], index[i - 1], neg);
          if (neg != (sdf[i + layer] < 0))
            m.quad(index[i], index[i - 1], index[i - 1 - nx], index[i - nx], neg);
        }
    }
    m.compact();
    if (m.nv < 30 || m.nf < 25)
      throw new IOException(
          "Not enough supported surface to make a mesh. Add overlapping views and avoid reflective"
              + " or transparent materials.");
    return m;
  }

  static final class Mesh {
    float[] xyz = new float[3072];
    int[] col = new int[1024], tri = new int[6144];
    int nv, nf;

    int vertex(float x, float y, float z, int color) throws IOException {
      if (nv >= 360000)
        throw new IOException(
            "Scene too complex at this resolution. Try Balanced or scan a smaller area.");
      if (nv == col.length) {
        col = Arrays.copyOf(col, nv * 2);
        xyz = Arrays.copyOf(xyz, nv * 6);
      }
      xyz[nv * 3] = x;
      xyz[nv * 3 + 1] = y;
      xyz[nv * 3 + 2] = z;
      col[nv] = color;
      return nv++;
    }

    void triangle(int a, int b, int c) {
      if (nf * 3 == tri.length) tri = Arrays.copyOf(tri, tri.length * 2);
      tri[nf * 3] = a;
      tri[nf * 3 + 1] = b;
      tri[nf * 3 + 2] = c;
      nf++;
    }

    void quad(int a, int b, int c, int d, boolean forward) {
      if (a == 0 || b == 0 || c == 0 || d == 0) return;
      a--;
      b--;
      c--;
      d--;
      if (forward) {
        triangle(a, b, c);
        triangle(a, c, d);
      } else {
        triangle(a, c, b);
        triangle(a, d, c);
      }
    }

    static int root(int[] par, int a) {
      while (a != par[a]) {
        par[a] = par[par[a]];
        a = par[a];
      }
      return a;
    }

    void compact() {
      int[] parent = new int[nv], sizes = new int[nv], remap = new int[nv];
      for (int i = 0; i < nv; i++) parent[i] = i;
      for (int j = 0; j < nf * 3; j += 3) {
        int a = root(parent, tri[j]), b = root(parent, tri[j + 1]), c = root(parent, tri[j + 2]);
        parent[b] = a;
        parent[c] = a;
      }
      for (int i = 0; i < nv; i++) sizes[root(parent, i)]++;
      int largest = 0;
      for (int s : sizes) largest = Math.max(largest, s);
      int min = Math.min(60, Math.max(6, largest / 950));
      int k = 0;
      for (int i = 0; i < nv; i++) {
        if (sizes[root(parent, i)] < min) {
          remap[i] = -1;
          continue;
        }
        remap[i] = k;
        col[k] = col[i];
        System.arraycopy(xyz, i * 3, xyz, k * 3, 3);
        k++;
      }
      nv = k;
      k = 0;
      for (int f = 0; f < nf; f++) {
        int a = remap[tri[f * 3]], b = remap[tri[f * 3 + 1]], c = remap[tri[f * 3 + 2]];
        if (a < 0 || b < 0 || c < 0) continue;
        tri[k * 3] = a;
        tri[k * 3 + 1] = b;
        tri[k * 3 + 2] = c;
        k++;
      }
      nf = k;
    }

    void write(File file, boolean metric, Tick cancel) throws Exception {
      try (BufferedWriter o =
          new BufferedWriter(
              new OutputStreamWriter(
                  new FileOutputStream(file), java.nio.charset.StandardCharsets.US_ASCII),
              65536)) {
        o.write(
            "ply\nformat ascii 1.0\ncomment PhotoRender local multi-view surface\ncomment unit "
                + (metric ? "metre" : "relative")
                + "\nelement vertex "
                + nv
                + "\n"
                + "property float x\n"
                + "property float y\n"
                + "property float z\n"
                + "property uchar red\n"
                + "property uchar green\n"
                + "property uchar blue\n"
                + "element face "
                + nf
                + "\nproperty list uchar int vertex_indices\nend_header\n");
        StringBuilder b = new StringBuilder(160);
        for (int i = 0; i < nv; i++) {
          if ((i & 2047) == 0) cancel.run();
          int p = col[i];
          b.setLength(0);
          b.append(xyz[i * 3])
              .append(' ')
              .append(xyz[i * 3 + 1])
              .append(' ')
              .append(xyz[i * 3 + 2])
              .append(' ')
              .append(p >> 16 & 255)
              .append(' ')
              .append(p >> 8 & 255)
              .append(' ')
              .append(p & 255)
              .append('\n');
          o.write(b.toString());
        }
        for (int i = 0; i < nf; i++) {
          if ((i & 4095) == 0) cancel.run();
          b.setLength(0);
          b.append("3 ")
              .append(tri[i * 3])
              .append(' ')
              .append(tri[i * 3 + 1])
              .append(' ')
              .append(tri[i * 3 + 2])
              .append('\n');
          o.write(b.toString());
        }
      }
    }
  }
}
