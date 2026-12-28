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
  private static final java.util.concurrent.ExecutorService SCRATCH_CLEANUP =
      java.util.concurrent.Executors.newSingleThreadExecutor();
  private static final Set<String> cleanupScheduled = new HashSet<>();
  private static final Set<String> repairing = new HashSet<>();
  private static boolean rescueCleanupScheduled;

  static File root(Context c) throws IOException {
    File d = new File(c.getFilesDir(), "scans").getCanonicalFile();
    if (!d.isDirectory() && !d.mkdirs() && !d.isDirectory())
      throw new IOException("Cannot open the local library.");
    return d;
  }

  static File checked(Context c, String path) throws IOException {
    File d = WorkspaceRescue.child(root(c), path);
    if (!WorkspaceRescue.regular(new File(d, "project.json")))
      throw new IOException("Project not found.");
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
    File base = new File(d, "project.json");
    if (base.length() > 1024L * 1024 || new File(d, "project.json.bak").length() > 1024L * 1024)
      throw new IOException("Project metadata is unreadable.");
    AtomicFile f = new AtomicFile(base);
    return validateRecord(new JSONObject(new String(f.readFully(), StandardCharsets.UTF_8)));
  }

  private static JSONObject validateRecord(JSONObject j) throws IOException {
    String mode = j.optString("mode"), status = j.optString("status");
    if (j.optString("name").trim().isEmpty()
        || !(mode.equals("object") || mode.equals("room"))
        || !Arrays.asList("draft", "queued", "rendering", "complete", "error").contains(status))
      throw new IOException("Project record is incomplete.");
    return j;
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
        try {
          File local = WorkspaceRescue.child(root(c), d.getPath());
          if (WorkspaceRescue.recognizable(local)) dirs.add(local);
        } catch (IOException ignored) {
        }
    return dirs;
  }

  static File checkedDamaged(Context c, String path) throws IOException {
    File d = WorkspaceRescue.child(root(c), path);
    if (ExampleScan.ID.equals(d.getName()) || !WorkspaceRescue.recognizable(d))
      throw new IOException("Damaged workspace not found.");
    return d;
  }

  private static boolean activeWorkspace(File d) {
    if (d.equals(ReconstructionService.current) || d.equals(PhotoImport.current)) return true;
    // Raw read: never silently rewrite a damaged record while checking admission.
    try {
      File m = new File(d, "project.json");
      if (!WorkspaceRescue.regular(m) || m.length() > 1024L * 1024) return false;
      JSONObject j =
          new JSONObject(new String(Files.readAllBytes(m.toPath()), StandardCharsets.UTF_8));
      String s = j.optString("status");
      return (s.equals("rendering") || s.equals("queued"))
          && PROCESS.equals(j.optString("process"));
    } catch (Exception e) {
      return false;
    }
  }

  private static boolean stillDamaged(File d) {
    try {
      File m = new File(d, "project.json");
      if (!WorkspaceRescue.regular(m) || m.length() > 1024L * 1024) return true;
      validateRecord(
          new JSONObject(new String(Files.readAllBytes(m.toPath()), StandardCharsets.UTF_8)));
      return WorkspaceRescue.marker(d);
    } catch (Exception e) {
      return true;
    }
  }

  static synchronized boolean rescueBusy(File d) {
    return d != null && (repairing.contains(d.getPath()) || activeWorkspace(d));
  }

  private static synchronized void beginDamagedOperation(File d) throws IOException {
    if (!stillDamaged(d))
      throw new IOException("Workspace record is readable now. Return to the library.");
    if (rescueBusy(d)) throw new IOException("Wait for the current operation to finish first.");
    repairing.add(d.getPath());
  }

  private static synchronized boolean damagedOperationAllowed(File d) {
    return repairing.contains(d.getPath()) && !activeWorkspace(d) && stillDamaged(d);
  }

  static File rescueCopy(Context c, String path, String name, String mode) throws Exception {
    File d = checkedDamaged(c, path);
    if (name == null
        || name.trim().isEmpty()
        || name.trim().length() > 80
        || !("object".equals(mode) || "room".equals(mode)))
      throw new IOException("Enter a name and choose Object or Room.");
    beginDamagedOperation(d);
    try {
      return WorkspaceRescue.recoverCopy(
          root(c),
          d.getPath(),
          () -> damagedOperationAllowed(d),
          (staging, summary) -> {
            String note = "Recovered copy. Original damaged workspace is unchanged.";
            if (summary.publicationUnresolved)
              note +=
                  " An unfinished previous publication was saved separately, not opened as a"
                      + " model.";
            else if (!summary.modelRetained)
              note += " Add views or reconstruct from retained frames.";
            if (summary.modelRetained && !summary.resultRetained)
              Files.write(
                  new File(staging, "result.json").toPath(),
                  new JSONObject()
                      .put(
                          "warnings",
                          new org.json.JSONArray()
                              .put(
                                  "Recovered stored geometry. Reconstruction details and absolute"
                                      + " scale are unknown."))
                      .toString()
                      .getBytes(StandardCharsets.UTF_8));
            write(
                staging,
                new JSONObject()
                    .put("name", name.trim())
                    .put("mode", mode)
                    .put("created", System.currentTimeMillis())
                    .put("quality", "balanced")
                    .put("status", "draft")
                    .put("rescuedFrom", d.getName())
                    .put("recoveryBackup", "rescue-original")
                    .put("stage", note));
          });
    } finally {
      synchronized (ProjectStore.class) {
        repairing.remove(d.getPath());
      }
    }
  }

  static void deleteDamaged(Context c, String path) throws Exception {
    File d = checkedDamaged(c, path);
    beginDamagedOperation(d);
    try {
      WorkspaceRescue.deleteSelected(root(c), d.getPath(), () -> damagedOperationAllowed(d));
    } finally {
      synchronized (ProjectStore.class) {
        repairing.remove(d.getPath());
      }
    }
  }

  static void cleanupAbandonedRescues(Context c) {
    Context app = c.getApplicationContext();
    synchronized (ProjectStore.class) {
      if (rescueCleanupScheduled || !repairing.isEmpty()) return;
      rescueCleanupScheduled = true;
    }
    SCRATCH_CLEANUP.execute(
        () -> {
          try {
            List<File> abandoned;
            synchronized (ProjectStore.class) {
              if (!repairing.isEmpty()) return;
              abandoned = WorkspaceRescue.detachAbandoned(root(app), true);
            }
            for (File trash : abandoned)
              try {
                WorkspaceRescue.erase(trash);
              } catch (IOException e) {
                android.util.Log.w("PhotoRender", "Rescue cleanup deferred", e);
              }
          } catch (Exception e) {
            android.util.Log.w("PhotoRender", "Rescue staging cleanup deferred", e);
          } finally {
            synchronized (ProjectStore.class) {
              rescueCleanupScheduled = false;
            }
          }
        });
  }

  static void exportDamagedPly(Context c, String path, android.net.Uri uri) throws Exception {
    if (uri == null || !"content".equals(uri.getScheme()))
      throw new IOException("Select a document destination.");
    File d = checkedDamaged(c, path);
    beginDamagedOperation(d);
    try {
      if (!WorkspaceRescue.hasSavedPly(d))
        throw new IOException("No stored PLY file is available.");
      try (OutputStream out = c.getContentResolver().openOutputStream(uri, "wt")) {
        if (out == null) throw new IOException("Could not open the selected document.");
        WorkspaceRescue.copyStoredPly(root(c), d.getPath(), () -> damagedOperationAllowed(d), out);
      }
    } finally {
      synchronized (ProjectStore.class) {
        repairing.remove(d.getPath());
      }
    }
  }

  static File[] frames(File d) {
    File dir = new File(d, "frames");
    if (!Files.isDirectory(dir.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
      return new File[0];
    File[] fs =
        dir.listFiles(
            (parent, n) ->
                n.matches("[0-9]+\\.json")
                    && WorkspaceRescue.regular(new File(parent, n))
                    && WorkspaceRescue.regular(
                        new File(parent, n.substring(0, n.length() - 5) + ".jpg")));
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
    if (j.has("captureBaseline")
        && !PROCESS.equals(j.optString("captureProcess"))
        && !d.equals(ReconstructionService.current)
        && !d.equals(PhotoImport.current)) finishCapture(d);
    if (j.has("importProcess") && !d.equals(PhotoImport.current)
        && !d.equals(ReconstructionService.current)) finishImport(d, true, false, 0, 0, "");
  }

  static synchronized void beginImport(File d) throws Exception {
    JSONObject j = read(d);
    String status = j.optString("status");
    if (status.equals("rendering") || status.equals("queued")
        || d.equals(ReconstructionService.current) || j.has("captureBaseline"))
      throw new IOException("Wait for the current operation to finish first.");
    if (j.has("importProcess")) finishImport(d, true, false, 0, 0, "");
    File[] committed = frames(d);
    // Keep status and stage untouched until an actual durable source change. In particular,
    // importing a duplicate must not erase a prior reconstruction error or mark a model stale.
    patch(d,
        "importBaseline", committed.length,
        "importBaselineRevision", FrameRevision.of(committed),
        "importProcess", PROCESS,
        "importFeedback", null);
  }

  static synchronized void finishImport(
      File d, boolean interrupted, boolean stopped, int duplicates, int skipped, String reason)
      throws Exception {
    JSONObject j = read(d);
    if (!j.has("importProcess")) return;
    // Do not touch the state of a reconstruction that is currently publishing.
    if (d.equals(ReconstructionService.current)
        || Arrays.asList("queued", "rendering").contains(j.optString("status"))) return;
    ImportRevision.Outcome outcome = ImportRevision.reconcile(
        j.has("importBaseline") ? j.optInt("importBaseline", -1) : null,
        j.optString("importBaselineRevision", ""), frames(d), interrupted, stopped,
        duplicates, skipped, reason);
    if (outcome.changed) {
      j.put("status", outcome.status(j.optString("status")));
      j.put("stage", outcome.stage(j.optString("stage"), hasStoredModel(d, j)));
    }
    j.put("importFeedback", outcome.feedback);
    j.remove("importBaseline");
    j.remove("importBaselineRevision");
    j.remove("importProcess");
    write(d, j);
  }

  /** A crash between RGB+JSON publication and this update is covered by the persisted baseline. */
  static synchronized void importFrameCommitted(File d) {
    try {
      JSONObject j = read(d);
      if (j.has("importBaseline") && d.equals(PhotoImport.current)
          && !d.equals(ReconstructionService.current)
          && !Arrays.asList("draft", "queued", "rendering").contains(j.optString("status"))) {
        patch(d, "status", "draft", "stage", "Source photos changed."
            + (hasStoredModel(d, j) ? " Previous model retained." : ""));
      }
    } catch (Exception e) {
      android.util.Log.w("PhotoRender", "Import checkpoint will reconcile on return", e);
    }
  }

  static synchronized void beginCapture(File d) throws Exception {
    // Resolve any abandoned checkpoint before recording a new one.
    if (read(d).has("captureBaseline")) finishCapture(d);
    File[] committed = frames(d);
    patch(
        d,
        "captureBaseline",
        committed.length,
        "captureBaselineRevision",
        FrameRevision.of(committed),
        "captureProcess",
        PROCESS);
  }

  static synchronized void finishCapture(File d) throws Exception {
    JSONObject j = read(d);
    if (!j.has("captureBaseline")) return;
    File[] committed = frames(d);
    int baseline = j.optInt("captureBaseline", committed.length);
    boolean changed =
        FrameRevision.changed(baseline, j.optString("captureBaselineRevision", ""), committed);
    if (changed) {
      int added = committed.length - baseline;
      String stage =
          added > 0
              ? added + " new frame" + (added == 1 ? "" : "s") + " saved."
              : "Saved source frames changed.";
      if (hasStoredModel(d, j)) stage += " Previous model retained.";
      patch(
          d,
          "status",
          "draft",
          "stage",
          stage,
          "importFeedback",
          null,
          "captureBaseline",
          null,
          "captureBaselineRevision",
          null,
          "captureProcess",
          null);
    } else
      patch(d, "captureBaseline", null, "captureBaselineRevision", null, "captureProcess", null);
  }

  /**
   * Optional after a durable JPEG+JSON commit; cold-start checkpoint still covers an interrupted
   * metadata write.
   */
  static synchronized void captureFrameCommitted(File d) {
    try {
      JSONObject j = read(d);
      if ("complete".equals(j.optString("status")) && !d.equals(ReconstructionService.current)) {
        patch(d, "status", "draft", "stage", "New source frames saved. Previous model retained.");
      }
    } catch (Exception e) {
      android.util.Log.w("PhotoRender", "Capture checkpoint will reconcile on return", e);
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
        "Frame selection updated. Original photos are kept.",
        "importFeedback",
        null);
  }

  static final class FrameRecord {
    final JSONObject data;
    final boolean readable, tracked, unknownOrigin;
    final String session;

    FrameRecord(JSONObject data, boolean readable, boolean tracked) {
      this.data = data;
      this.readable = readable;
      session = tracked ? ReconSelection.sessionId(data.opt("sessionId")) : null;
      this.unknownOrigin = tracked && session == null;
      this.tracked = tracked && session != null;
    }
  }

  static FrameRecord frameRecord(File meta) {
    try {
      JSONObject j = Reconstruction.json(meta);
      int w = j.getInt("width"), h = j.getInt("height");
      if (w < 32 || h < 32) return new FrameRecord(j, false, false);
      boolean tracked =
          Reconstruction.rigid(Reconstruction.arr(j.optJSONArray("pose"), 16))
              && Reconstruction.camera(Reconstruction.arr(j.optJSONArray("intrinsics"), 4), w, h);
      return new FrameRecord(j, true, tracked);
    } catch (Exception e) {
      return new FrameRecord(null, false, false);
    }
  }

  static FrameSources inventory(File[] files) {
    return inventory(files, Collections.emptySet());
  }

  static FrameSources inventory(File[] files, Set<String> excluded) {
    FrameSources report = new FrameSources();
    // File indices are append-only and define stable order independently of selected frames.
    File[] ordered = files.clone();
    Arrays.sort(
        ordered,
        Comparator.comparingLong(
                (File f) -> {
                  try {
                    return Long.parseLong(SelectedFrames.stem(f.getName()));
                  } catch (NumberFormatException e) {
                    return Long.MAX_VALUE;
                  }
                })
            .thenComparing(File::getName));
    for (File meta : ordered) {
      boolean included = SelectedFrames.used(meta, excluded);
      FrameRecord record = frameRecord(meta);
      if (!record.readable) {
        report.invalid(included);
        continue;
      }
      if (record.tracked)
        report.tracked(record.session, SelectedFrames.stem(meta.getName()), included);
      else if (record.unknownOrigin) report.unknownOrigin(included);
      else report.photo(included);
    }
    return report;
  }

  static void cleanupRecoveredScratch(File d) {
    String path = d.getPath();
    synchronized (ProjectStore.class) {
      if (!new File(d, ".render-work").exists() && RenderFiles.detachedScratch(d).isEmpty()) return;
      if (!cleanupScheduled.add(path)) return;
    }
    SCRATCH_CLEANUP.execute(
        () -> {
          try {
            List<File> garbage;
            synchronized (ProjectStore.class) {
              // Queue admission and this atomic detach cannot race. Never wait for recursive
              // deletion on UI.
              JSONObject j = read(d);
              String state = j.optString("status");
              if (d.equals(ReconstructionService.current)
                  || state.equals("queued")
                  || state.equals("rendering")) return;
              RenderFiles.detachScratch(d, true);
              garbage = RenderFiles.detachedScratch(d);
            }
            // A new render can use its own new .render-work now. Detached directories are never
            // render inputs.
            for (File trash : garbage)
              try {
                erase(trash);
              } catch (IOException e) {
                android.util.Log.w("PhotoRender", "Scratch cleanup deferred", e);
              }
          } catch (Exception e) {
            android.util.Log.w("PhotoRender", "Scratch recovery cleanup deferred", e);
          } finally {
            synchronized (ProjectStore.class) {
              cleanupScheduled.remove(path);
            }
          }
        });
  }

  /** Publication requires both nonempty regular outputs. Do not use for stored-file inspection. */
  static boolean hasModel(File d) {
    return WorkspaceRescue.hasSavedModel(d);
  }

  static boolean activePublication(File d, JSONObject j) {
    String status = j.optString("status");
    return d.equals(ReconstructionService.current) || status.equals("queued") || status.equals("rendering");
  }

  static boolean hasStoredModel(File d, JSONObject j) {
    return StoredModel.inspectable(d, activePublication(d, j));
  }

  static JSONObject modelMetadata(File d) {
    try {
      return new JSONObject(ResultMetadata.read(new File(d, "result.json")));
    } catch (Exception unavailable) {
      return null;
    }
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
