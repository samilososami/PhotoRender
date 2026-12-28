package com.samilososami.photorender;

import java.util.*;

public class RegionColour {
  static ReconScene.View camera(double cam) {
    int n = 96;
    ReconScene.View v =
        new ReconScene.View("v", n, n, new int[n * n], new double[] {80, 80, 47.5, 47.5});
    v.ar(new double[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, cam, 0, 0, 1});
    Arrays.fill(v.support, (byte) ReconScene.SENSOR);
    Arrays.fill(v.z, 1f);
    return v;
  }

  static ReconColor.Image rgb(int color) {
    int[] c = new int[96 * 96];
    Arrays.fill(c, color);
    return new ReconColor.Image(96, 96, c);
  }

  static void check(boolean observeWrongPanel) throws Exception {
    ReconVolume.Mesh mesh = new ReconVolume.Mesh();
    int n = 22;
    for (int panel = 0; panel < 2; panel++) {
      for (int y = 0; y < n; y++)
        for (int x = 0; x < n; x++)
          mesh.vertex((panel == 0 ? -2f : 2f) + (x - 11) * .03f, (y - 11) * .03f, -1, 0x646464);
      int offset = panel * n * n;
      for (int y = 0; y < n - 1; y++)
        for (int x = 0; x < n - 1; x++) {
          int a = offset + y * n + x;
          mesh.triangle(a, a + 1, a + n);
          mesh.triangle(a + 1, a + n + 1, a + n);
        }
    }
    float[] xyz = mesh.xyz.clone();
    int[] faces = mesh.tri.clone();
    ReconColor color = new ReconColor(mesh, .004f);
    for (double loc : new double[] {-2.03, -2, -1.97})
      color.offer(camera(loc), rgb(0x969696), () -> {});
    color.offer(camera(2), rgb(0xff0000), () -> {});
    color.validate(camera(-2.01), rgb(0x969696), () -> {});
    color.validate(camera(-1.99), rgb(0x969696), () -> {});
    if (observeWrongPanel) {
      ReconScene.View partial = camera(2);
      // Keep only a small central section, so the global gate still favours improving left panel.
      for (int y = 0; y < partial.h; y++)
        for (int x = 0; x < partial.w; x++)
          if (x < 38 || x > 56 || y < 38 || y > 56) partial.support[y * partial.w + x] = 0;
      color.validate(partial, rgb(0x646464), () -> {});
    }
    if (!color.accepted())
      throw new AssertionError("Global colour gate should accept strong local improvement");
    if (color.apply() != n * n)
      throw new AssertionError("Only validated left panel must be recoloured");
    for (int i = 0; i < mesh.nv; i++) {
      if (i < n * n && mesh.col[i] == 0x646464)
        throw new AssertionError("Left panel lost verified detail");
      if (i >= n * n && mesh.col[i] != 0x646464)
        throw new AssertionError("Unobserved or worsened region recoloured");
    }
    if (!Arrays.equals(xyz, mesh.xyz) || !Arrays.equals(faces, mesh.tri))
      throw new AssertionError("Geometry changed");
  }

  public static void main(String[] args) throws Exception {
    check(false);
    check(true);
    System.out.println(
        "PASS: held-out unseen region and locally worse region both retain original RGB; geometry"
            + " exact.");
  }
}
