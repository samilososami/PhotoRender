package com.samilososami.photorender;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.JSONObject;

/** Private, versioned project records. No client supplied display name is used as a path. */
final class ProjectStore {
  static final String PROCESS = UUID.randomUUID().toString();
  static final String CHANGE = "com.samilososami.photorender.PROJECT_CHANGED";

  static File root(Context c) throws IOException {
    File d = new File(c.getFilesDir(), "scans").getCanonicalFile();
    if (!d.isDirectory() && !d.mkdirs() && !d.isDirectory())
      throw new IOException("Cannot open the local library.");
    return d;
  }

  static File checked(Context c, String path) throws IOException {
    if (path == null) throw new IOException("No project selected.");
    File d = new File(path).getCanonicalFile();
    if (!root(c).equals(d.getParentFile())
        || !d.isDirectory()
        || !new File(d, "project.json").isFile()) throw new IOException("Project not found.");
    return d;
  }

  static synchronized File create(Context c, String name, String mode) throws Exception {
    File d = new File(root(c), UUID.randomUUID().toString());
    if (!new File(d, "frames").mkdirs())
      throw new IOException("Could not create a project. Check free space.");
    try {
      JSONObject j =
          new JSONObject()
              .put("name", name)
              .put("mode", mode)
              .put("created", System.currentTimeMillis())
              .put("quality", "balanced")
              .put("status", "draft");
      write(d, j);
      return d;
    } catch (Exception e) {
      erase(d);
      throw e;
    }
  }

  static synchronized JSONObject read(File d) throws Exception {
    AtomicFile f = new AtomicFile(new File(d, "project.json"));
    return new JSONObject(new String(f.readFully(), StandardCharsets.UTF_8));
  }

  static synchronized void write(File d, JSONObject j) throws Exception {
    AtomicFile f = new AtomicFile(new File(d, "project.json"));
    FileOutputStream out = f.startWrite();
    try {
      out.write(j.toString().getBytes(StandardCharsets.UTF_8));
      f.finishWrite(out);
    } catch (Exception e) {
      f.failWrite(out);
      throw e;
    }
  }

  static synchronized void patch(File d, Object... kv) throws Exception {
    JSONObject j = read(d);
    for (int i = 0; i < kv.length; i += 2) j.put((String) kv[i], kv[i + 1]);
    write(d, j);
  }

  static synchronized List<File> list(Context c) throws IOException {
    ArrayList<File> dirs = new ArrayList<>();
    File[] entries = root(c).listFiles();
    if (entries != null)
      for (File d : entries)
        if (!d.getName().startsWith(".") && d.isDirectory() && new File(d, "project.json").isFile())
          dirs.add(d);
    return dirs;
  }

  static File[] frames(File d) {
    File[] fs =
        new File(d, "frames")
            .listFiles(
                (dir, n) ->
                    n.matches("[0-9]+\\.json")
                        && new File(dir, n.substring(0, n.length() - 5) + ".jpg").isFile());
    if (fs == null) return new File[0];
    Arrays.sort(fs);
    return fs;
  }

  static int nextFrame(File d) {
    int highest = -1;
    File[] fs = new File(d, "frames").listFiles();
    if (fs != null)
      for (File f : fs) {
        String n = f.getName();
        int i = n.indexOf('.');
        if (i < 1) continue;
        try {
          int v = Integer.parseInt(n.substring(0, i));
          if (v >= 0 && v < 99999999) highest = Math.max(highest, v);
        } catch (NumberFormatException ignored) {
        }
      }
    return highest + 1;
  }

  static synchronized void recover(File d, JSONObject j) throws Exception {
    String s = j.optString("status");
    boolean abandonedQueue =
        s.equals("queued")
            && !d.equals(ReconstructionService.current)
            && System.currentTimeMillis() - j.optLong("queuedAt", 0) > 30_000L;
    boolean abandonedRender = s.equals("rendering") && !d.equals(ReconstructionService.current);
    if ((s.equals("rendering") || s.equals("queued"))
        && (!PROCESS.equals(j.optString("process")) || abandonedQueue || abandonedRender)) {
      patch(
          d,
          "status",
          "error",
          "stage",
          "Reconstruction interrupted. Your source frames are safe. Tap Reconstruct to start"
              + " again.",
          "percent",
          0);
    }
  }

  static Set<String> exclusions(JSONObject j) {
    Set<String> ids = new LinkedHashSet<>();
    org.json.JSONArray a = j.optJSONArray("excludeFrames");
    if (a != null)
      for (int i = 0; i < a.length(); i++) {
        String v = a.optString(i, "");
        if (v.matches("[0-9]+")) ids.add(v);
      }
    return ids;
  }

  static synchronized void select(File d, String id, boolean include) throws Exception {
    if (!id.matches("[0-9]+") || !new File(new File(d, "frames"), id + ".json").isFile())
      throw new IOException("Frame no longer exists.");
    JSONObject j = read(d);
    String state = j.optString("status");
    if (state.equals("rendering") || state.equals("queued") || d.equals(PhotoImport.current))
      throw new IOException("Wait for the current operation to finish first.");
    Set<String> ids = exclusions(j);
    if (include) ids.remove(id);
    else ids.add(id);
    patch(
        d,
        "excludeFrames",
        new org.json.JSONArray(ids),
        "status",
        "draft",
        "stage",
        "Frame selection updated. Original photos are kept.");
  }

  static FrameSources inventory(File[] files) {
    FrameSources report = new FrameSources();
    for (File meta : files)
      try {
        JSONObject j = Reconstruction.json(meta);
        int width = j.getInt("width"), height = j.getInt("height");
        if (width < 32 || height < 32) {
          report.unreadable++;
          continue;
        }
        if (Reconstruction.rigid(Reconstruction.arr(j.optJSONArray("pose"), 16))
            && Reconstruction.camera(
                Reconstruction.arr(j.optJSONArray("intrinsics"), 4), width, height))
          report.tracked(j.optString("sessionId", "legacy"));
        else report.photo();
      } catch (Exception e) {
        report.unreadable++;
      }
    return report;
  }

  static boolean hasModel(File d) {
    return new File(d, "model.ply").length() > 0 && new File(d, "result.json").length() > 0;
  }

  static void changed(Context c, File d) {
    c.sendBroadcast(
        new android.content.Intent(CHANGE)
            .setPackage(c.getPackageName())
            .putExtra("scan_dir", d.getPath()));
  }

  static void erase(File d) throws IOException {
    if (!Files.isSymbolicLink(d.toPath()) && d.isDirectory()) {
      File[] files = d.listFiles();
      if (files == null) throw new IOException("Unable to read project files.");
      for (File f : files) erase(f);
    }
    Files.deleteIfExists(d.toPath());
  }

  static String message(Throwable e) {
    String m = e.getMessage();
    return m == null || m.trim().isEmpty() ? "The device could not finish this operation." : m;
  }

  private ProjectStore() {}
}
