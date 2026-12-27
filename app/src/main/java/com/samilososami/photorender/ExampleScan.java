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

  static synchronized File ensure(Context c) throws Exception {
    File base = ProjectStore.root(c), d = new File(base, ID);
    AssetManager a = c.getAssets();
    byte[] raw = read(a.open(ASSETS + "/result.json"), 1 << 20);
    JSONObject result = new JSONObject(new String(raw, StandardCharsets.UTF_8));
    if (result.optInt("vertices", 0) < 1) throw new IOException("Missing reference geometry.");
    if (d.isDirectory()
        && ProjectStore.hasModel(d)
        && Arrays.equals(raw, Files.readAllBytes(new File(d, "result.json").toPath()))) {
      JSONObject existing = ProjectStore.read(d);
      if (!existing.optBoolean("reference")) throw new IOException("Example location is already occupied.");
      if ("Pottery · synthetic example".equals(existing.optString("name"))) {
        ProjectStore.patch(d, "name", "Synthetic pottery");
      }
      return d;
    }
    File tmp = new File(base, ".example-incoming");
    if (tmp.exists()) ProjectStore.erase(tmp);
    if (!new File(tmp, "frames").mkdirs()) throw new IOException("Cannot cache the example model.");
    try {
      try (InputStream s = new BufferedInputStream(a.open(ASSETS + "/model.ply"), 65536);
          FileOutputStream o = new FileOutputStream(new File(tmp, "model.ply"))) {
        byte[] b = new byte[65536];
        int n;
        while ((n = s.read(b)) != -1) o.write(b, 0, n);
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
      if (d.exists()) {
        JSONObject j = ProjectStore.read(d);
        if (!j.optBoolean("reference")) throw new IOException("This example’s location is in use.");
        ProjectStore.erase(d);
      }
      Files.move(tmp.toPath(), d.toPath(), StandardCopyOption.ATOMIC_MOVE);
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
