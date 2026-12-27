// SPDX-License-Identifier: MIT
// Renders the *provided* PLY vertices/faces; no mesh hole filling or smoothing.
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <vector>
using namespace std;
struct P {
  float x, y, z;
};
extern "C" void draw(const float *xyz, const float *rgb, const int *faces,
                     int nv, int nf, int w, int h, float yaw, float pitch,
                     float scale, float cx, float cy, float cz, int mode,
                     uint8_t *out) {
  fill(out, out + 4 * w * h, 0);
  vector<P> p(nv);
  vector<float> zbuf(w * h, -1e10f);
  float sy = sin(yaw), ay = cos(yaw), sp = sin(pitch), ap = cos(pitch);
  for (int i = 0; i < nv; i++) {
    float x = xyz[i * 3] - cx, y = xyz[i * 3 + 1] - cy, z = xyz[i * 3 + 2] - cz;
    float dx = x * ay - z * sy, dz = x * sy + z * ay, dy = -dz * sp + y * ap;
    dz = dz * ap + y * sp;
    p[i] = {w * .5f + dx * scale, h * .5f - dy * scale, dz};
  }
  if (mode == 2) {
    for (int i = 0; i < nv; i++) {
      int x = round(p[i].x), y = round(p[i].y);
      if (x < 1 || x >= w - 1 || y < 1 || y >= h - 1)
        continue;
      for (int u = 0; u <= 1; u++)
        for (int t = 0; t <= 1; t++) {
          int q = (x + u) + (y + t) * w;
          if (p[i].z < zbuf[q])
            continue;
          zbuf[q] = p[i].z;
          for (int c = 0; c < 3; c++)
            out[4 * q + c] = rgb[i * 3 + c];
          out[4 * q + 3] = 255;
        }
    }
    return;
  }
  for (int k = 0; k < nf; k++) {
    int ia = faces[k * 3], ib = faces[k * 3 + 1], ic = faces[k * 3 + 2];
    P a = p[ia], b = p[ib], c = p[ic];
    float ar = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
    if (abs(ar) < .00001f)
      continue;
    int xl = max(0, (int)ceil(min({a.x, b.x, c.x}))),
        xh = min(w - 1, (int)floor(max({a.x, b.x, c.x}))),
        yl = max(0, (int)ceil(min({a.y, b.y, c.y}))),
        yh = min(h - 1, (int)floor(max({a.y, b.y, c.y})));
    float dx1 = b.x - a.x, dy1 = b.y - a.y, dz1 = (b.z - a.z) * scale,
          dx2 = c.x - a.x, dy2 = c.y - a.y, dz2 = (c.z - a.z) * scale;
    float nx = dy1 * dz2 - dz1 * dy2, ny = dz1 * dx2 - dx1 * dz2, nz = ar,
          l = sqrt(nx * nx + ny * ny + nz * nz);
    if (nz < 0)
      l = -l;
    float lam = max(0.f, (-.65f * nx - .5f * ny + .55f * nz) / l);
    for (int y = yl; y <= yh; y++)
      for (int x = xl; x <= xh; x++) {
        float wb = ((x - a.x) * (c.y - a.y) - (y - a.y) * (c.x - a.x)) / ar,
              wc = ((b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)) / ar,
              wa = 1 - wb - wc;
        if (min({wa, wb, wc}) < -.00001f)
          continue;
        int q = y * w + x;
        float z = wa * a.z + wb * b.z + wc * c.z;
        if (z < zbuf[q])
          continue;
        zbuf[q] = z;
        for (int ch = 0; ch < 3; ch++) {
          float v = mode == 0 ? wa * rgb[ia * 3 + ch] + wb * rgb[ib * 3 + ch] +
                                    wc * rgb[ic * 3 + ch]
                              : (ch == 0   ? 191.f
                                 : ch == 1 ? 224.f
                                           : 172.f) *
                                    (.30f + .70f * lam);
          out[q * 4 + ch] = min(255.f, max(0.f, v));
        }
        out[q * 4 + 3] = 255;
      }
  }
}
