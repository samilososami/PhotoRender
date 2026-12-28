package com.samilososami.photorender;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/**
 * Optional, explicitly synthetic reference. Built only from a separately validated engine output.
 */
final class ExampleScan {
  static final String ASSETS = "examples/pottery", ID = "c73f80d9-aef1-41c4-bae9-a6f6f77325b1";

  static boolean available(Context c) {
    try {
      String[] a = c.getAssets().list(ASSETS);
      List<String> items = Arrays.asList(a == null ? new String[0] : a);
      return items.contains("model.ply") && items.contains("result.json");
    } catch (IOException e) {
      return false;
    }
  }

  static byte[] read(InputStream is, int max) throws IOException {
    try (InputStream s = is;
        ByteArrayOutputStream o = new ByteArrayOutputStream()) {
      byte[] b = new byte[4096];
      int n;
      while ((n = s.read(b)) != -1) {
        if (o.size() + n > max) throw new IOException("Example metadata too large");
        o.write(b, 0, n);
      }
      return o.toByteArray();
    }
  }

  private static JSONObject referenceCache(File base, File d) throws Exception {
    File local = WorkspaceRescue.child(base, d.getPath());
    JSONObject record = ProjectStore.read(local);
    String name = record.optString("name");
    if (!Boolean.TRUE.equals(record.opt("reference")) || !Boolean.TRUE.equals(record.opt("synthetic"))
        || !(name.equals("Synthetic pottery") || name.equals("Pottery · synthetic example"))
        || ProjectStore.activePublication(local, record) || local.equals(PhotoImport.current)
        || !StoredModel.disposableReferenceFiles(local))
      throw new IOException("The example location contains other saved data. Nothing was replaced.");
    return record;
  }

  static synchronized File ensure(Context c) throws Exception {
    File base = ProjectStore.root(c), d = new File(base, ID);
    AssetManager a = c.getAssets();
    byte[] raw = read(a.open(ASSETS + "/result.json"), ResultMetadata.MAX_BYTES);
    JSONObject result = new JSONObject(new String(raw, StandardCharsets.UTF_8));
    if (!StoredModel.recordedMetadata(result.opt("vertices"), result.opt("faces"), result.opt("metric")))
      throw new IOException("Missing reference geometry metadata.");
    JSONObject existing = WorkspaceRescue.present(d) ? referenceCache(base, d) : null;
    ReferenceAsset.Fingerprint geometry = ReferenceAsset.stream(
        a.open(ASSETS + "/model.ply"), null, ReferenceAsset.MAX_BUNDLED_BYTES);
    if (existing != null) {
      boolean matches = false;
      try {
        matches = ProjectStore.hasModel(d)
            && Arrays.equals(raw, ResultMetadata.bytes(new File(d, "result.json")))
            && ReferenceAsset.matches(new File(d, "model.ply"), geometry);
      } catch (IOException unavailable) {
        // Known disposable cache only: regenerate below, never parse an unbounded sidecar.
      }
      if (matches) {
        if ("Pottery · synthetic example".equals(existing.optString("name")))
          ProjectStore.patch(d, "name", "Synthetic pottery");
        return d;
      }
    }
    File tmp = Files.createTempDirectory(base.toPath(), ".example-incoming-").toFile();
    File retired = null;
    try {
      if (!new File(tmp, "frames").mkdirs()) throw new IOException("Cannot cache the example model.");
      try (InputStream s = new BufferedInputStream(a.open(ASSETS + "/model.ply"), 65536);
          FileOutputStream o = new FileOutputStream(new File(tmp, "model.ply"))) {
        if (!geometry.same(ReferenceAsset.stream(s, o, geometry.size)))
          throw new IOException("The bundled reference changed while copying.");
        o.getFD().sync();
      }
      Files.write(new File(tmp, "result.json").toPath(), raw);
      ProjectStore.write(
          tmp,
          new JSONObject()
              .put("name", "Synthetic pottery")
              .put("mode", "object")
              .put("created", System.currentTimeMillis())
              .put("quality", "balanced")
              .put("status", "complete")
              .put("synthetic", true)
              .put("reference", true));
      if (WorkspaceRescue.present(d)) {
        referenceCache(base, d);
        retired = new File(base, ".example-retired-" + UUID.randomUUID());
        Files.move(d.toPath(), retired.toPath(), StandardCopyOption.ATOMIC_MOVE);
      }
      try {
        Files.move(tmp.toPath(), d.toPath(), StandardCopyOption.ATOMIC_MOVE);
      } catch (Exception failed) {
        if (retired != null && !WorkspaceRescue.present(d))
          Files.move(retired.toPath(), d.toPath(), StandardCopyOption.ATOMIC_MOVE);
        throw failed;
      }
      if (retired != null)
        try { ProjectStore.erase(retired); } catch (IOException ignored) { }
      return d;
    } finally {
      if (tmp.exists())
        try {
          ProjectStore.erase(tmp);
        } catch (IOException ignored) {
        }
    }
  }
}
