package com.samilososami.photorender;
import static com.samilososami.photorender.ReconScene.*;

import java.io.*;
import java.util.*;
/**
 * CLI for testing the very same TSDF/surface-net classes on a desktop JVM. It
 * is not the Android pipeline.
 */
public final class HostGeometry {
  public static void main(String[] args) throws Exception {
    List<View> views = new ArrayList<>();
    try (DataInputStream d = new DataInputStream(
             new BufferedInputStream(new FileInputStream(args[0])))) {
      int n = d.readInt();
      for (int t = 0; t < n; t++) {
        int w = d.readInt(), h = d.readInt();
        double[] k = new double[4], pose = new double[16];
        for (int i = 0; i < 4; i++)
          k[i] = d.readDouble();
        for (int i = 0; i < 16; i++)
          pose[i] = d.readDouble();
        int[] rgb = new int[w * h];
        for (int i = 0; i < rgb.length; i++)
          rgb[i] = d.readInt();
        View v = new View(Integer.toString(t), w, h, rgb, k);
        v.ar(pose);
        for (int i = 0; i < rgb.length; i++) {
          v.z[i] = d.readUnsignedShort() * .001f;
          v.support[i] = (byte)(v.z[i] > 0 ? SENSOR : 0);
        }
        views.add(v);
      }
    }
    System.out.println("Cross-view evidence: " +
                       Arrays.toString(ReconScene.verify(views, () -> {})));
    ReconVolume volume =
        new ReconVolume(views, false, args[2].equals("object"));
    for (View view : views)
      volume.integrate(view, () -> {});
    ReconVolume.Mesh mesh = volume.surface(() -> {});
    mesh.write(new File(args[1]), true, () -> {});
    System.out.println("Host JVM geometry: " + mesh.nv + " vertices / " +
                       mesh.nf + " faces.");
  }
}
