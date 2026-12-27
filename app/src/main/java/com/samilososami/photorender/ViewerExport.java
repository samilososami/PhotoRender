package com.samilososami.photorender;

import java.io.*;
import java.nio.charset.StandardCharsets;

/** Output remains in source coordinates. glTF is Y-up; no silent normalization or axis swap. */
final class ViewerExport {
  interface Progress {
    void update(int pct) throws IOException;
  }

  static void copy(InputStream input, OutputStream output, long size, Progress progress)
      throws IOException {
    byte[] buf = new byte[128 * 1024];
    long done = 0;
    int last = -1, read;
    while ((read = input.read(buf)) != -1) {
      output.write(buf, 0, read);
      done += read;
      int pc = size > 0 ? (int) Math.min(99, 100L * done / size) : 0;
      if (pc != last) {
        last = pc;
        progress.update(pc);
      }
      if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }
    if (done != size) throw new IOException("The source changed while saving.");
    output.flush();
    progress.update(100);
  }

  static void ply(ViewerMesh m, OutputStream output, Progress progress, Boolean metric)
      throws IOException {
    if (m.vertices() == 0) throw new IOException("No geometry to export.");
    BufferedWriter o =
        new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.US_ASCII), 65536);
    o.write(
        "ply\n"
            + "format ascii 1.0\n"
            + "comment PhotoRender trimmed copy; open boundaries, no caps\n"
            + "comment unit "
            + (metric == null ? "unknown" : metric ? "estimated_metre" : "relative")
            + "\nelement vertex "
            + m.vertices()
            + "\n"
            + "property float x\n"
            + "property float y\n"
            + "property float z\n"
            + "property uchar red\n"
            + "property uchar green\n"
            + "property uchar blue\n"
            + "element face "
            + m.faces()
            + "\nproperty list uchar int vertex_indices\nend_header\n");
    StringBuilder b = new StringBuilder(160);
    for (int i = 0; i < m.vertices(); i++) {
      if ((i & 4095) == 0) check(progress, (int) (65L * i / m.vertices()));
      b.setLength(0);
      b.append(m.xyz[3 * i])
          .append(' ')
          .append(m.xyz[3 * i + 1])
          .append(' ')
          .append(m.xyz[3 * i + 2])
          .append(' ')
          .append(m.rgba[4 * i] & 255)
          .append(' ')
          .append(m.rgba[4 * i + 1] & 255)
          .append(' ')
          .append(m.rgba[4 * i + 2] & 255)
          .append('\n');
      o.write(b.toString());
    }
    for (int i = 0; i < m.faces(); i++) {
      if ((i & 4095) == 0) check(progress, 65 + (int) (35L * i / m.faces()));
      b.setLength(0);
      b.append("3 ")
          .append(m.tri[3 * i])
          .append(' ')
          .append(m.tri[3 * i + 1])
          .append(' ')
          .append(m.tri[3 * i + 2])
          .append('\n');
      o.write(b.toString());
    }
    o.flush();
    progress.update(100);
  }

  static void glb(ViewerMesh m, OutputStream output, Progress progress) throws IOException {
    glb(m, output, progress, null);
  }

  static void glb(ViewerMesh m, OutputStream output, Progress progress, Boolean metric)
      throws IOException {
    if (m.vertices() == 0) throw new IOException("No geometry to export.");
    int n = m.vertices(),
        f = m.faces(),
        pos = n * 12,
        col = n * 8,
        idx = m.tri.length * 4,
        bin = pos + col + idx;
    // Reconstruction stores colors sampled from sRGB photographs. COLOR_0 must be linear.
    String spec =
        "{\"asset\":{\"version\":\"2.0\",\"generator\":\"PhotoRender\"},\"extensionsUsed\":[\"KHR_materials_unlit\"],"
            + "\"extras\":{\"photorenderScale\":\""
            + (metric == null ? "not_recorded" : metric ? "estimated_metres" : "relative_units")
            + "\"},\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0}],"
            + "\"meshes\":[{\"name\":\"Scan\",\"primitives\":[{\"attributes\":{\"POSITION\":0,\"COLOR_0\":1},\"mode\":"
            + (f > 0 ? 4 : 0)
            + (f > 0 ? ",\"indices\":2" : "")
            + ",\"material\":0}]}],\"materials\":[{\"name\":\"Captured"
            + " color\",\"doubleSided\":true,\"pbrMetallicRoughness\":{\"metallicFactor\":0,\"roughnessFactor\":1},\"extensions\":{\"KHR_materials_unlit\":{}}}],"
            + "\"buffers\":[{\"byteLength\":"
            + bin
            + "}],\"bufferViews\":["
            + "{\"buffer\":0,\"byteOffset\":0,\"byteLength\":"
            + pos
            + ",\"target\":34962},"
            + "{\"buffer\":0,\"byteOffset\":"
            + pos
            + ",\"byteLength\":"
            + col
            + ",\"target\":34962}"
            + (f > 0
                ? ",{\"buffer\":0,\"byteOffset\":"
                    + (pos + col)
                    + ",\"byteLength\":"
                    + idx
                    + ",\"target\":34963}"
                : "")
            + "],"
            + "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":"
            + n
            + ",\"type\":\"VEC3\",\"min\":"
            + v3(m.min)
            + ",\"max\":"
            + v3(m.max)
            + "},"
            + "{\"bufferView\":1,\"componentType\":5123,\"normalized\":true,\"count\":"
            + n
            + ",\"type\":\"VEC4\"}"
            + (f > 0
                ? ",{\"bufferView\":2,\"componentType\":5125,\"count\":"
                    + m.tri.length
                    + ",\"type\":\"SCALAR\"}"
                : "")
            + "]}";
    byte[] json = spec.getBytes(StandardCharsets.UTF_8);
    int len = (json.length + 3) & ~3;
    BufferedOutputStream out = new BufferedOutputStream(output, 131072);
    i32(out, 0x46546c67);
    i32(out, 2);
    i32(out, 12 + 8 + len + 8 + bin);
    i32(out, len);
    i32(out, 0x4e4f534a);
    out.write(json);
    for (int j = json.length; j < len; j++) out.write(32);
    i32(out, bin);
    i32(out, 0x004e4942);
    for (int i = 0; i < m.xyz.length; i++) {
      if ((i & 16383) == 0) check(progress, (int) ((long) i * 400 / m.xyz.length / 10));
      i32(out, Float.floatToIntBits(m.xyz[i]));
    }
    int[] linear = new int[256];
    for (int c = 0; c < 256; c++) {
      double x = c / 255.0;
      linear[c] =
          (int) Math.round(65535 * (x <= 0.04045 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4)));
    }
    for (int i = 0; i < n; i++) {
      if ((i & 4095) == 0) check(progress, 40 + (int) (30L * i / n));
      for (int j = 0; j < 3; j++) i16(out, linear[m.rgba[4 * i + j] & 255]);
      i16(out, 65535);
    }
    for (int i = 0; i < m.tri.length; i++) {
      if ((i & 16383) == 0) check(progress, 70 + (int) (30L * i / m.tri.length));
      i32(out, m.tri[i]);
    }
    out.flush();
    progress.update(100);
  }

  private static String v3(float[] v) {
    return "[" + v[0] + "," + v[1] + "," + v[2] + "]";
  }

  private static void i16(OutputStream o, int v) throws IOException {
    o.write(v);
    o.write(v >>> 8);
  }

  private static void i32(OutputStream o, int v) throws IOException {
    i16(o, v);
    i16(o, v >>> 16);
  }

  private static void check(Progress p, int n) throws IOException {
    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    p.update(n);
  }
}
