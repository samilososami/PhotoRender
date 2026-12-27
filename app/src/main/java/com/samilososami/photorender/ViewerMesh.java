package com.samilososami.photorender;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A validated, unchanged in-memory copy of the ASCII reconstruction surface. */
final class ViewerMesh {
  final float[] xyz, min, max;
  final byte[] rgba;
  final int[] tri;

  int vertices() {
    return xyz.length / 3;
  }

  int faces() {
    return tri.length / 3;
  }

  ViewerMesh(float[] xyz, byte[] rgba, int[] tri, float[] min, float[] max) {
    this.xyz = xyz;
    this.rgba = rgba;
    this.tri = tri;
    this.min = min;
    this.max = max;
  }

  static ViewerMesh read(File file) throws IOException {
    if (!file.isFile()) throw new IOException("The scan has no model.ply file.");
    if (file.length() > 480L * 1024 * 1024)
      throw new IOException("This model exceeds the viewer's 480 MB input limit.");
    try (BufferedReader in =
        new BufferedReader(
            new InputStreamReader(new FileInputStream(file), StandardCharsets.US_ASCII), 65536)) {
      if (!"ply".equals(in.readLine()) || !"format ascii 1.0".equals(in.readLine()))
        throw bad("expected an ASCII PLY 1.0 file");
      List<String> cols = new ArrayList<>();
      String part = "";
      int n = -1, f = 0;
      boolean end = false, faceSeen = false, faceList = false;
      for (int i = 0; i < 256; i++) {
        String s = in.readLine();
        if (s == null) break;
        String[] t = s.trim().split("\\s+");
        if (t[0].equals("end_header")) {
          end = true;
          break;
        }
        if (t[0].equals("comment") || t[0].equals("obj_info") || t[0].isEmpty()) continue;
        if (t[0].equals("element") && t.length == 3) {
          part = t[1];
          int count = count(t[2]);
          if (part.equals("vertex") && n < 0 && !faceSeen) n = count;
          else if (part.equals("face") && n >= 0 && !faceSeen) {
            f = count;
            faceSeen = true;
          } else throw bad("unsupported element order or element: " + part);
        } else if (t[0].equals("property") && part.equals("vertex") && t.length == 3) {
          if (cols.size() >= 48 || cols.contains(t[2])) throw bad("invalid vertex property list");
          cols.add(t[2]);
        } else if (t[0].equals("property")
            && part.equals("face")
            && t.length == 5
            && t[1].equals("list")
            && (t[4].equals("vertex_indices") || t[4].equals("vertex_index"))
            && !faceList) faceList = true;
        else throw bad("unsupported property declaration");
      }
      if (!end || n < 1 || (f > 0 && !faceList)) throw bad("incomplete header or no vertices");
      int[] p = {
        cols.indexOf("x"),
        cols.indexOf("y"),
        cols.indexOf("z"),
        cols.indexOf("red"),
        cols.indexOf("green"),
        cols.indexOf("blue")
      };
      for (int v : p) if (v < 0) throw bad("missing XYZ or RGB vertex data");
      long estimate = 48L * n + 42L * f;
      if (n > 2_000_000
          || f > 3_000_000
          || estimate > Math.min(Runtime.getRuntime().maxMemory() * 0.55, 240L * 1024 * 1024))
        throw new IOException("This mesh is too large to inspect safely on this device.");
      float[] xyz = new float[n * 3];
      byte[] rgba = new byte[n * 4];
      int[] tri = new int[f * 3];
      float[] min = {Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
      float[] max = {Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY};
      String[] fields = new String[cols.size()];
      for (int i = 0; i < n; i++) {
        if ((i & 2047) == 0 && Thread.currentThread().isInterrupted())
          throw new InterruptedIOException();
        String s = in.readLine();
        if (s == null || s.length() > 2048) throw bad("missing or oversized vertex " + i);
        StringTokenizer row = new StringTokenizer(s);
        for (int j = 0; j < fields.length; j++) {
          if (!row.hasMoreTokens()) throw bad("incomplete vertex " + i);
          fields[j] = row.nextToken();
        }
        if (row.hasMoreTokens()) throw bad("too many vertex properties");
        for (int j = 0; j < 3; j++) {
          float a = Float.parseFloat(fields[p[j]]);
          if (!Float.isFinite(a) || Math.abs(a) > 1e12f)
            throw bad("invalid coordinate at vertex " + i);
          xyz[3 * i + j] = a;
          min[j] = Math.min(a, min[j]);
          max[j] = Math.max(a, max[j]);
          int c = Integer.parseInt(fields[p[j + 3]]);
          if (c < 0 || c > 255) throw bad("invalid RGB at vertex " + i);
          rgba[4 * i + j] = (byte) c;
        }
        rgba[4 * i + 3] = (byte) 255;
      }
      for (int i = 0; i < f; i++) {
        if ((i & 2047) == 0 && Thread.currentThread().isInterrupted())
          throw new InterruptedIOException();
        String s = in.readLine();
        if (s == null || s.length() > 256) throw bad("missing or oversized triangle " + i);
        StringTokenizer row = new StringTokenizer(s);
        if (row.countTokens() != 4 || !row.nextToken().equals("3"))
          throw bad("non-triangle face at " + i);
        for (int j = 0; j < 3; j++) {
          int ix = Integer.parseInt(row.nextToken());
          if (ix < 0 || ix >= n) throw bad("invalid vertex index at face " + i);
          tri[3 * i + j] = ix;
        }
      }
      String tail;
      while ((tail = in.readLine()) != null) {
        if (!tail.trim().isEmpty()) throw bad("unexpected data after declared geometry");
      }
      return new ViewerMesh(xyz, rgba, tri, min, max);
    } catch (NumberFormatException e) {
      throw bad("invalid numeric field");
    }
  }

  private static int count(String s) throws IOException {
    int n = Integer.parseInt(s);
    if (n < 0) throw bad("invalid element count");
    return n;
  }

  private static IOException bad(String reason) {
    return new IOException("Cannot read scan: " + reason + ".");
  }
}
