package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.util.Arrays;

/**
 * Colour-only projection of source RGB onto already extracted, indexed geometry. The mesh
 * coordinates and triangle indices are never modified. No synthetic image, UV or depth.
 */
final class ReconColor {
  static final class Image {
    final int w, h;
    final int[] rgb;

    Image(int w, int h, int[] rgb) {
      this.w = w;
      this.h = h;
      this.rgb = rgb;
    }

    int color(double u, double v) {
      int x = (int) u, y = (int) v, i = x + y * w;
      double a = u - x, b = v - y;
      double A = (1 - a) * (1 - b), B = a * (1 - b), C = (1 - a) * b, D = a * b;
      int p = rgb[i], q = rgb[i + 1], r = rgb[i + w], s = rgb[i + w + 1], out = 0;
      for (int sh = 16; sh >= 0; sh -= 8)
        out |=
            ((int)
                    Math.round(
                        A * (p >> sh & 255)
                            + B * (q >> sh & 255)
                            + C * (r >> sh & 255)
                            + D * (s >> sh & 255)))
                << sh;
      return out;
    }
  }

  static final int CANDIDATES = 3;
  final MeshPass pass;

  ReconColor(ReconVolume.Mesh mesh, float voxel) {
    pass = new MeshPass(mesh, voxel);
  }

  void offer(View v, Image im, Tick check) throws Exception {
    pass.offer(v, im, check);
  }

  void validate(View v, Image im, Tick check) throws Exception {
    pass.process(v, im, check, true);
  }

  boolean accepted() {
    return pass.validationViews >= 2
        && pass.validationSamples >= 500
        && pass.afterError < pass.beforeError * .95
        && pass.improvedViews * 2 >= pass.validationViews;
  }

  int apply() {
    return accepted() ? pass.commit() : 0;
  }

  int validationViews() {
    return pass.validationViews;
  }

  double beforeError() {
    return pass.validationViews == 0 ? 0 : pass.beforeError / pass.validationViews;
  }

  double afterError() {
    return pass.validationViews == 0 ? 0 : pass.afterError / pass.validationViews;
  }

  static final class MeshPass {
    final ReconVolume.Mesh mesh;
    final float voxel;
    final float[] normal, weights;
    final int[] colors;
    float[] localGain;
    byte[] localWitnesses;
    int[] proposed;
    boolean[] refinable;
    int validationViews, improvedViews, validationSamples;
    double beforeError, afterError;

    MeshPass(ReconVolume.Mesh m, float voxel) {
      mesh = m;
      this.voxel = voxel;
      normal = new float[m.nv * 3];
      weights = new float[m.nv * CANDIDATES];
      colors = new int[weights.length];
      // Area-weighted geometric normals, only for RGB sampling preference.
      for (int t = 0; t < m.nf; t++) {
        int a = m.tri[t * 3] * 3, b = m.tri[t * 3 + 1] * 3, c = m.tri[t * 3 + 2] * 3;
        float ux = m.xyz[b] - m.xyz[a],
            uy = m.xyz[b + 1] - m.xyz[a + 1],
            uz = m.xyz[b + 2] - m.xyz[a + 2];
        float vx = m.xyz[c] - m.xyz[a],
            vy = m.xyz[c + 1] - m.xyz[a + 1],
            vz = m.xyz[c + 2] - m.xyz[a + 2];
        float nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        normal[a] += nx;
        normal[a + 1] += ny;
        normal[a + 2] += nz;
        normal[b] += nx;
        normal[b + 1] += ny;
        normal[b + 2] += nz;
        normal[c] += nx;
        normal[c + 1] += ny;
        normal[c + 2] += nz;
      }
      for (int i = 0; i < m.nv * 3; i += 3) {
        double mag =
            Math.sqrt(
                normal[i] * normal[i]
                    + normal[i + 1] * normal[i + 1]
                    + normal[i + 2] * normal[i + 2]);
        if (mag > 1e-14) {
          normal[i] /= mag;
          normal[i + 1] /= mag;
          normal[i + 2] /= mag;
        }
      }
    }

    void offer(View v, Image im, Tick check) throws Exception {
      process(v, im, check, false);
    }

    void process(View v, Image im, Tick check, boolean validation) throws Exception {
      if (validation && proposed == null) prepare();
      double baseErr = 0, newErr = 0, ws = 0;
      int samples = 0;
      if (v.r == null || im.w < 2 || im.h < 2 || im.w * 1L * im.h > 1200000) return;
      double sx = im.w / (double) v.w, sy = im.h / (double) v.h;
      float[] p = mesh.xyz;
      double[] r = v.r, c = v.c, k = v.k;
      for (int i = 0; i < mesh.nv; i++) {
        if ((i & 4095) == 0) check.run();
        int off = i * 3;
        double X = p[off] - c[0], Y = p[off + 1] - c[1], Z = p[off + 2] - c[2];
        double d = r[6] * X + r[7] * Y + r[8] * Z;
        if (d <= 0) continue;
        double u = k[0] * (r[0] * X + r[1] * Y + r[2] * Z) / d + k[2],
            t = k[1] * (r[3] * X + r[4] * Y + r[5] * Z) / d + k[3];
        if (!(u >= 1 && t >= 1 && u < v.w - 2 && t < v.h - 2)) continue;
        int x = (int) u, y = (int) t, j = x + y * v.w;
        double ax = u - x, ay = t - y;
        int j1 = j + 1, j2 = j + v.w, j3 = j2 + 1;
        if (!independent(v.support[j])
            || !independent(v.support[j1])
            || !independent(v.support[j2])
            || !independent(v.support[j3])) continue;
        float z0 = v.z[j], z1 = v.z[j1], z2 = v.z[j2], z3 = v.z[j3];
        double lo = Math.min(Math.min(z0, z1), Math.min(z2, z3)),
            hi = Math.max(Math.max(z0, z1), Math.max(z2, z3));
        // A projected vertex must lie on continuous, independently observed camera depth.
        double tol = Math.max(voxel * 1.6, d * .009);
        if (hi - lo > Math.max(voxel * 3.2, d * .023)) continue;
        double measured = (1 - ay) * (z0 + (z1 - z0) * ax) + ay * (z2 + (z3 - z2) * ax),
            err = Math.abs(measured - d);
        if (err > tol) continue;
        double length = Math.sqrt(X * X + Y * Y + Z * Z),
            angle = -(normal[off] * X + normal[off + 1] * Y + normal[off + 2] * Z) / length;
        if (!(angle > .19)) continue;
        // Apparent texel density and front-facing angles dominate oblique / distant captures.
        double a2 = angle * angle, position = 1 - err / tol;
        double w =
            a2
                * a2
                * a2
                * (.22 + .78 * position * position)
                * (v.support[j] == SENSOR
                        && v.support[j1] == SENSOR
                        && v.support[j2] == SENSOR
                        && v.support[j3] == SENSOR
                    ? 1
                    : .6)
                * (im.w / Math.max(1., v.w))
                / (d * d);
        int q = i * CANDIDATES, weak = q;
        for (int s = 1; s < CANDIDATES; s++) if (weights[q + s] < weights[weak]) weak = q + s;
        if (!validation && w <= weights[weak]) continue;
        double U = (u + .5) * sx - .5, V = (t + .5) * sy - .5;
        if (U < 0 || V < 0 || U >= im.w - 1 || V >= im.h - 1) continue;
        int p0 = im.color(U, V);
        if (validation) {
          if (!refinable[i]) continue;
          // Independent validation photos never influenced proposed colours. Give each
          // sufficiently visible validation frame equal weight; score comparable vertices.
          double qweight = Math.max(.02, a2 * position);
          double orig = error(mesh.col[i], p0), candidate = error(proposed[i], p0);
          baseErr += qweight * orig;
          newErr += qweight * candidate;
          localGain[i] += (float) (qweight * (orig - candidate));
          if (localWitnesses[i] < 100) localWitnesses[i]++;
          ws += qweight;
          samples++;
        } else {
          colors[weak] = p0;
          weights[weak] = (float) w;
        }
      }
      if (validation && samples >= 50 && ws > 0) {
        validationSamples += samples;
        validationViews++;
        double base = baseErr / ws, after = newErr / ws;
        beforeError += base;
        afterError += after;
        if (after < base) improvedViews++;
      }
    }

    static double error(int a, int b) {
      return (Math.abs((a >> 16 & 255) - (b >> 16 & 255))
              + Math.abs((a >> 8 & 255) - (b >> 8 & 255))
              + Math.abs((a & 255) - (b & 255)))
          / 3.;
    }

    void prepare() {
      proposed = Arrays.copyOf(mesh.col, mesh.nv);
      refinable = new boolean[mesh.nv];
      localGain = new float[mesh.nv];
      localWitnesses = new byte[mesh.nv];
      for (int i = 0; i < mesh.nv; i++) {
        int q = i * CANDIDATES;
        double sum = 0, R = 0, G = 0, B = 0;
        float best = 0;
        for (int s = q; s < q + CANDIDATES; s++) best = Math.max(best, weights[s]);
        if (best <= 0) continue;
        // Only comparable, well-facing projections blend, instead of averaging all visible images.
        int support = 0;
        for (int s = q; s < q + CANDIDATES; s++) {
          double w = weights[s];
          if (w < best * .19) continue;
          int p = colors[s];
          sum += w;
          R += w * (p >> 16 & 255);
          G += w * (p >> 8 & 255);
          B += w * (p & 255);
          support++;
        }
        if (sum <= 0) continue;
        int old = mesh.col[i];
        double blend = support >= 2 ? .94 : .72;
        int ou =
            ((int) Math.round((1 - blend) * (old >> 16 & 255) + blend * R / sum) << 16)
                | ((int) Math.round((1 - blend) * (old >> 8 & 255) + blend * G / sum) << 8)
                | (int) Math.round((1 - blend) * (old & 255) + blend * B / sum);
        if (ou != old) {
          proposed[i] = ou;
          refinable[i] = true;
        }
      }
    }

    int commit() {
      if (proposed == null) prepare();
      int changed = 0;
      for (int i = 0; i < mesh.nv; i++)
        if (refinable[i] && localWitnesses[i] >= 1 && localGain[i] >= 0.20f) {
          mesh.col[i] = proposed[i];
          changed++;
        }
      return changed;
    }
  }
}
