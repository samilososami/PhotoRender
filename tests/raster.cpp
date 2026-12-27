// SPDX-License-Identifier: MIT
// Perspective-correct software rasterizer; pixel centers at integer
// coordinates. Mesh stream: counts (int32 vertices, triangles) then xyz,nxyz,uv
// float32 and uint32 indices. Scene is genuinely projected per view; z-buffer
// stores optical-axis depth, never ray distance.
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <string>
#include <vector>
using namespace std;
struct V {
  float x, y, z, nx, ny, nz, u, v;
};
struct P {
  float x, y, iz;
};
int main(int argc, char **argv) {
  if (argc != 9)
    return 2;
  FILE *f = fopen(argv[1], "rb");
  if (!f)
    return 3;
  int nv, nf;
  if (fread(&nv, 4, 1, f) != 1 || fread(&nf, 4, 1, f) != 1 || nv <= 0 ||
      nf <= 0)
    return 4;
  vector<V> v(nv);
  vector<unsigned> idx(nf * 3);
  if (fread(v.data(), sizeof(V), nv, f) != (size_t)nv ||
      fread(idx.data(), 4, nf * 3, f) != (size_t)nf * 3)
    return 5;
  fclose(f);
  int W = atoi(argv[4]), H = atoi(argv[5]), tw = atoi(argv[6]),
      th = atoi(argv[7]), flat = atoi(argv[8]);
  vector<uint8_t> tex(tw * th * 3);
  f = fopen(argv[2], "rb");
  if (!f || fread(tex.data(), 1, tex.size(), f) != tex.size())
    return 6;
  fclose(f);
  float m[16];
  for (auto &x : m)
    if (scanf("%f", &x) != 1)
      return 7;
  float fx, fy, cx, cy;
  if (scanf("%f%f%f%f", &fx, &fy, &cx, &cy) != 4)
    return 7;
  vector<P> p(nv);
  vector<float> d(W * H, 1e15f);
  vector<uint8_t> rgb(W * H * 3);
  for (int j = 0; j < H; j++)
    for (int i = 0; i < W; i++) {
      float r = hypot((i - W * .48f) / W, (j - H * .43f) / H),
            t = std::max(0.f, 1.f - 1.6f * r);
      int q = 3 * (j * W + i);
      rgb[q] = 27 + 18 * t;
      rgb[q + 1] = 29 + 19 * t;
      rgb[q + 2] = 28 + 17 * t;
    }
  for (int j = 0; j < nv; j++) {
    V a = v[j];
    float x = a.x - m[3], y = a.y - m[7], z = a.z - m[11],
          cz = -(x * m[2] + y * m[6] + z * m[10]);
    p[j] = {cx + fx * (x * m[0] + y * m[4] + z * m[8]) / cz,
            cy - fy * (x * m[1] + y * m[5] + z * m[9]) / cz, 1.f / cz};
  }
  for (int k = 0; k < nf; k++) {
    int ia = idx[k * 3], ib = idx[k * 3 + 1], ic = idx[k * 3 + 2];
    P a = p[ia], b = p[ib], c = p[ic];
    if (min({a.iz, b.iz, c.iz}) <= 0)
      continue;
    float ar = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
    if (abs(ar) < .00001f)
      continue;
    int xl = max(0, (int)ceil(min({a.x, b.x, c.x}))),
        xh = min(W - 1, (int)floor(max({a.x, b.x, c.x}))),
        yl = max(0, (int)ceil(min({a.y, b.y, c.y}))),
        yh = min(H - 1, (int)floor(max({a.y, b.y, c.y})));
    for (int j = yl; j <= yh; j++)
      for (int i = xl; i <= xh; i++) {
        float wb = ((i - a.x) * (c.y - a.y) - (j - a.y) * (c.x - a.x)) / ar,
              wc = ((b.x - a.x) * (j - a.y) - (b.y - a.y) * (i - a.x)) / ar,
              wa = 1 - wb - wc;
        if (min({wa, wb, wc}) < -.00001f)
          continue;
        int q = j * W + i;
        float z = 1.f / (wa * a.iz + wb * b.iz + wc * c.iz);
        if (z >= d[q])
          continue;
        d[q] = z;
        wa *= a.iz * z;
        wb *= b.iz * z;
        wc *= c.iz * z;
        V A = v[ia], B = v[ib], C = v[ic];
        float u = wa * A.u + wb * B.u + wc * C.u,
              t = wa * A.v + wb * B.v + wc * C.v;
        int ti = 3 * (min(th - 1, max(0, int(t * th))) * tw +
                      min(tw - 1, max(0, int(u * tw))));
        float nx = wa * A.nx + wb * B.nx + wc * C.nx,
              ny = wa * A.ny + wb * B.ny + wc * C.ny,
              nz = wa * A.nz + wb * B.nz + wc * C.nz,
              nn = 1 / sqrtf(max(1.e-10f, nx * nx + ny * ny + nz * nz));
        nx *= nn;
        ny *= nn;
        nz *= nn;
        float key = max(0.f, -.62f * nx + .66f * ny + .42f * nz),
              rim = max(0.f, .5f * nx + .48f * ny - .7f * nz);
        float lum = flat ? 1.f : .48f + .51f * key + .15f * rim;
        for (int ch = 0; ch < 3; ch++)
          rgb[q * 3 + ch] = min(255.f, tex[ti + ch] * lum);
      }
  }
  f = fopen((std::string(argv[3]) + ".rgb").c_str(), "wb");
  if (!f)
    return 9;
  fwrite(rgb.data(), 1, rgb.size(), f);
  fclose(f);
  vector<uint16_t> mm(W * H);
  for (int i = 0; i < W * H; i++)
    mm[i] = d[i] > 65 ? 0 : lroundf(d[i] * 1000.f);
  f = fopen((std::string(argv[3]) + ".depth").c_str(), "wb");
  if (!f)
    return 9;
  fwrite(mm.data(), 2, mm.size(), f);
  fclose(f);
  return 0;
}
