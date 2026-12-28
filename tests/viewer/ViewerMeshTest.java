package com.samilososami.photorender;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class ViewerMeshTest {
  static Path folder;

  static String header(int n, int f) {
    return "ply\nformat ascii 1.0\ncomment QA fixture; not a reconstructed scene\nelement vertex "
        + n
        + "\n"
        + "property float x\n"
        + "property float y\n"
        + "property float z\n"
        + "property uchar red\n"
        + "property uchar green\n"
        + "property uchar blue\n"
        + "element face "
        + f
        + "\nproperty list uchar int vertex_indices\nend_header\n";
  }

  static void assertTrue(boolean b, String m) {
    if (!b) throw new AssertionError(m);
  }

  static void reject(String name, String s) throws Exception {
    File copy = folder.resolve(name + ".ply").toFile();
    Files.writeString(copy.toPath(), s);
    try {
      ViewerMesh.read(copy);
      throw new AssertionError("did not reject: " + name);
    } catch (IOException ok) {
      System.out.println("reject " + name + ": " + ok.getMessage());
    }
  }

  static void write(ViewerMesh m, Path p, Boolean metric) throws Exception {
    try (OutputStream o = Files.newOutputStream(p)) {
      int[] last = {-1};
      ViewerExport.glb(
          m,
          o,
          v -> {
            assertTrue(v >= last[0], "decreasing progress");
            last[0] = v;
          },
          metric);
      assertTrue(last[0] == 100, "progress incomplete");
    }
  }

  public static void main(String[] args) throws Exception {
    folder = Path.of(args[0]);
    Files.createDirectories(folder);
    File meshFile = folder.resolve("fixture.ply").toFile();
    String verts = "-1 0 0 255 0 0\n2 0 0 0 255 0\n0 0 3 0 0 255\n0 1.5 0 192 127 64\n";
    String tri = "3 0 1 3\n3 1 2 3\n3 2 0 3\n3 0 2 1\n";
    Files.writeString(meshFile.toPath(), header(4, 4) + verts + tri);
    ViewerMesh m = ViewerMesh.read(meshFile);
    assertTrue(m.vertices() == 4 && m.faces() == 4, "counts");
    assertTrue(
        Arrays.equals(m.min, new float[] {-1, 0, 0})
            && Arrays.equals(m.max, new float[] {2, 1.5f, 3}),
        "bbox");
    write(m, folder.resolve("fixture.glb"), true);
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    try (InputStream in = Files.newInputStream(meshFile.toPath())) {
      ViewerExport.copy(in, o, meshFile.length(), p -> {});
    }
    assertTrue(
        Arrays.equals(o.toByteArray(), Files.readAllBytes(meshFile.toPath())), "PLY changed");
    Files.writeString(folder.resolve("points.ply"), header(4, 0) + verts);
    write(
        ViewerMesh.read(folder.resolve("points.ply").toFile()),
        folder.resolve("points.glb"),
        false);
    String alt =
        "ply\n"
            + "format ascii 1.0\n"
            + "element vertex 1\n"
            + "property uchar green\n"
            + "property float x\n"
            + "property float nx\n"
            + "property uchar blue\n"
            + "property float z\n"
            + "property uchar red\n"
            + "property float y\n"
            + "end_header\n"
            + "22 0.1 0 33 0.2 11 0.3\n";
    File a = folder.resolve("properties.ply").toFile();
    Files.writeString(a.toPath(), alt);
    ViewerMesh am = ViewerMesh.read(a);
    assertTrue(
        am.rgba[0] == 11 && am.rgba[1] == 22 && am.rgba[2] == 33 && am.xyz[1] == .3f,
        "property order");
    reject("index", header(4, 1) + verts + "3 0 1 4\n");
    reject("truncated", header(4, 4) + verts + tri.substring(0, tri.lastIndexOf("3 ")));
    reject("nan", header(1, 0) + "0 0 NaN 0 1 2\n");
    reject("rgb", header(1, 0) + "0 0 0 -12 255 255\n");
    reject("non-triangle", header(4, 1) + verts + "4 0 1 2 3\n");
    reject("trailing", header(4, 0) + verts + "0 0 0 0 0 0\n");
    reject("excessive", header(2_000_001, 0));
    reject("no-geometry", header(0, 0));
    reject("missing-colour", header(4, 0).replace("property uchar red\n", "") + verts);
    ViewerMesh trimmed = ViewerCrop.select(m, new int[] {0, 100, 0, 100, 0, 50}, () -> false);
    assertTrue(trimmed.vertices() == 3 && trimmed.faces() == 1, "crop counts");
    assertTrue(Arrays.equals(trimmed.tri, new int[] {0, 1, 2}), "crop index remap");
    assertTrue(
        Arrays.equals(trimmed.xyz, new float[] {-1, 0, 0, 2, 0, 0, 0, 1.5f, 0}),
        "crop preserved coordinates");
    assertTrue(
        Arrays.equals(
            trimmed.rgba, new byte[] {-1, 0, 0, -1, 0, -1, 0, -1, (byte) 192, 127, 64, -1}),
        "crop preserved colors");
    assertTrue(Arrays.equals(trimmed.max, new float[] {2, 1.5f, 0}), "trim bounds");
    try (OutputStream stream = Files.newOutputStream(folder.resolve("trimmed.ply"))) {
      ViewerExport.ply(trimmed, stream, v -> {}, true);
    }
    ViewerMesh back = ViewerMesh.read(folder.resolve("trimmed.ply").toFile());
    assertTrue(
        Arrays.equals(back.xyz, trimmed.xyz)
            && Arrays.equals(back.rgba, trimmed.rgba)
            && Arrays.equals(back.tri, trimmed.tri),
        "trim PLY round-trip");
    write(trimmed, folder.resolve("trimmed.glb"), true);
    assertTrue(
        m.vertices() == 4
            && m.faces() == 4
            && Arrays.equals(Files.readAllBytes(meshFile.toPath()), o.toByteArray()),
        "source changed on crop");
    ViewerMesh empty = ViewerCrop.select(m, new int[] {45, 55, 0, 100, 0, 100}, () -> false);
    assertTrue(empty.vertices() == 0 && empty.faces() == 0, "empty crop");
    assertTrue(ViewerDetails.shown(m, empty) == empty, "empty details must not borrow source geometry");
    assertTrue(ViewerDetails.bounds(empty, true).equals("Unavailable for an empty selection.")
        && ViewerDetails.bounds(empty, false).equals("Unavailable for an empty selection."), "empty bounds unavailable for every scale");
    assertTrue(ViewerDetails.bounds(trimmed, true).equals("3.00 × 1.50 × 0.00 m"), "nonempty trimmed bounds retained");
    File potteryFile = new File("app/src/main/assets/examples/pottery/model.ply");
    byte[] potteryBefore = Files.readAllBytes(potteryFile.toPath());
    ViewerMesh pottery = ViewerMesh.read(potteryFile);
    ViewerMesh potteryEmpty = ViewerCrop.select(pottery, new int[] {0, 10, 0, 10, 0, 10}, () -> false);
    assertTrue(potteryEmpty.vertices() == 0 && potteryEmpty.faces() == 0
        && ViewerDetails.shown(pottery, potteryEmpty) == potteryEmpty
        && ViewerDetails.bounds(potteryEmpty, true).equals("Unavailable for an empty selection."), "bundled pottery XYZ 0–10% empty details");
    ViewerMesh potteryReset = ViewerCrop.select(pottery, ViewerCrop.full(), () -> false);
    assertTrue(potteryReset == pottery && potteryReset.vertices() == 34242 && potteryReset.faces() == 67654
        && ViewerDetails.bounds(potteryReset, true).endsWith(" m")
        && Arrays.equals(potteryBefore, Files.readAllBytes(potteryFile.toPath())), "reset full pottery counts and original bytes");
    try {
      ViewerExport.glb(empty, new ByteArrayOutputStream(), p -> {});
      throw new AssertionError("exported empty");
    } catch (IOException ok) {
    }
    assertTrue(ViewerCrop.select(m, ViewerCrop.full(), () -> false) == m, "reset source");
    ViewerMesh points = ViewerMesh.read(folder.resolve("points.ply").toFile());
    ViewerMesh pc = ViewerCrop.select(points, new int[] {0, 100, 0, 100, 0, 50}, () -> false);
    assertTrue(pc.vertices() == 3 && pc.faces() == 0, "point selection");
    try {
      ViewerCrop.select(m, new int[] {80, 10, 0, 100, 0, 100}, () -> false);
      throw new AssertionError("inverted limits");
    } catch (IOException ok) {
    }
    try {
      ViewerCrop.select(m, new int[] {0, 100, 0, 100, 0, 50}, () -> true);
      throw new AssertionError("cancelled crop ran");
    } catch (InterruptedIOException ok) {
    }
    System.out.println(
        "PASS trim: whole triangles, no invented caps, remapped indices, unchanged"
            + " coordinates/colors/source, empty guard, reset, points, cancellation");
    System.out.println(
        "PASS: real indexed surface, arbitrary property order, pure points, source copy, malformed"
            + " file checks");
  }
}
