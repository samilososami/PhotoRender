// SPDX-License-Identifier: MIT
// Exact Euclidean point-to-triangle distance, accelerated by a median-split
// BVH. Binary stdin: int32 nV,nF,nQ; nV xyz float32, nF triples uint32, nQ xyz
// float32. stdout: nQ Euclidean distances as float64. No alignment or primitive
// approximation.
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <limits>
#include <numeric>
#include <vector>
struct V {
  double x = 0, y = 0, z = 0;
  double operator[](int i) const { return i == 0 ? x : i == 1 ? y : z; }
  V operator-(V a) const { return {x - a.x, y - a.y, z - a.z}; }
  V operator+(V a) const { return {x + a.x, y + a.y, z + a.z}; }
  V operator*(double s) const { return {x * s, y * s, z * s}; }
  double dot(V a) const { return x * a.x + y * a.y + z * a.z; }
  double sq() const { return dot(*this); }
};
struct Tri {
  V a, b, c, m;
};
double segment(V p, V a, V b) {
  V ab = b - a;
  double t = std::clamp((p - a).dot(ab) / std::max(1e-30, ab.sq()), 0., 1.);
  return (p - (a + ab * t)).sq();
}
double triangle(V p, const Tri &t) {
  V a = t.a, b = t.b, c = t.c, ab = b - a, ac = c - a, ap = p - a;
  double d1 = ab.dot(ap), d2 = ac.dot(ap);
  if (d1 <= 0 && d2 <= 0)
    return ap.sq();
  V bp = p - b;
  double d3 = ab.dot(bp), d4 = ac.dot(bp);
  if (d3 >= 0 && d4 <= d3)
    return bp.sq();
  double vc = d1 * d4 - d3 * d2;
  if (vc <= 0 && d1 >= 0 && d3 <= 0)
    return segment(p, a, b);
  V cp = p - c;
  double d5 = ab.dot(cp), d6 = ac.dot(cp);
  if (d6 >= 0 && d5 <= d6)
    return cp.sq();
  double vb = d5 * d2 - d1 * d6;
  if (vb <= 0 && d2 >= 0 && d6 <= 0)
    return segment(p, a, c);
  double va = d3 * d6 - d5 * d4;
  if (va <= 0 && d4 - d3 >= 0 && d5 - d6 >= 0)
    return segment(p, b, c);
  double det = va + vb + vc;
  if (det <= 1e-30)
    return std::min({segment(p, a, b), segment(p, b, c), segment(p, c, a)});
  return (p - (a + ab * (vb / det) + ac * (vc / det))).sq();
}
struct Box {
  double l[3] = {INFINITY, INFINITY, INFINITY},
         h[3] = {-INFINITY, -INFINITY, -INFINITY};
  void add(V a) {
    for (int i = 0; i < 3; i++) {
      l[i] = std::min(l[i], a[i]);
      h[i] = std::max(h[i], a[i]);
    }
  }
  double bound(V p) const {
    double s = 0;
    for (int i = 0; i < 3; i++) {
      double e = std::max({0., l[i] - p[i], p[i] - h[i]});
      s += e * e;
    }
    return s;
  }
};
struct Node {
  Box b;
  int start, end, lc = -1, rc = -1;
};
struct BVH {
  std::vector<Tri> ts;
  std::vector<int> ids;
  std::vector<Node> ns;
  int build(int s, int e) {
    Node n;
    n.start = s;
    n.end = e;
    Box center;
    for (int i = s; i < e; i++) {
      auto &t = ts[ids[i]];
      n.b.add(t.a);
      n.b.add(t.b);
      n.b.add(t.c);
      center.add(t.m);
    }
    int k = ns.size();
    ns.push_back(n);
    if (e - s > 8) {
      int dim = 0;
      for (int i = 1; i < 3; i++)
        if (center.h[i] - center.l[i] > center.h[dim] - center.l[dim])
          dim = i;
      int m = (s + e) / 2;
      std::nth_element(
          ids.begin() + s, ids.begin() + m, ids.begin() + e,
          [&](int a, int b) { return ts[a].m[dim] < ts[b].m[dim]; });
      int lc = build(s, m), rc = build(m, e);
      ns[k].lc = lc;
      ns[k].rc = rc;
    }
    return k;
  }
  void visit(int i, V p, double &best) const {
    const Node &n = ns[i];
    if (n.b.bound(p) >= best)
      return;
    if (n.lc < 0) {
      for (int j = n.start; j < n.end; j++)
        best = std::min(best, triangle(p, ts[ids[j]]));
      return;
    }
    double a = ns[n.lc].b.bound(p), b = ns[n.rc].b.bound(p);
    if (a < b) {
      if (a < best)
        visit(n.lc, p, best);
      if (b < best)
        visit(n.rc, p, best);
    } else {
      if (b < best)
        visit(n.rc, p, best);
      if (a < best)
        visit(n.lc, p, best);
    }
  }
};
int main() {
  uint32_t cnt[3];
  if (fread(cnt, 4, 3, stdin) != 3 || !cnt[0] || !cnt[1] || !cnt[2])
    return 2;
  std::vector<V> verts;
  verts.reserve(cnt[0]);
  float f[3];
  for (uint32_t i = 0; i < cnt[0]; i++) {
    if (fread(f, 4, 3, stdin) != 3)
      return 3;
    verts.push_back({f[0], f[1], f[2]});
  }
  BVH tree;
  tree.ts.reserve(cnt[1]);
  for (uint32_t i = 0; i < cnt[1]; i++) {
    uint32_t t[3];
    if (fread(t, 4, 3, stdin) != 3 || *std::max_element(t, t + 3) >= cnt[0])
      return 4;
    auto a = verts[t[0]], b = verts[t[1]], c = verts[t[2]];
    tree.ts.push_back({a, b, c, (a + b + c) * (1. / 3)});
  }
  tree.ids.resize(cnt[1]);
  std::iota(tree.ids.begin(), tree.ids.end(), 0);
  tree.ns.reserve(cnt[1] / 3);
  tree.build(0, cnt[1]);
  for (uint32_t i = 0; i < cnt[2]; i++) {
    if (fread(f, 4, 3, stdin) != 3)
      return 5;
    double best = INFINITY;
    tree.visit(0, {f[0], f[1], f[2]}, best);
    double d = sqrt(std::max(0., best));
    if (fwrite(&d, 8, 1, stdout) != 1)
      return 6;
  }
  return 0;
}
