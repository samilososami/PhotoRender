package com.samilososami.photorender;

import android.content.Context;
import android.graphics.*;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.*;
import org.json.JSONObject;

/** Copies only documents explicitly selected in the system picker. No broad media permission. */
final class PhotoImport {
  static volatile File current;
  static volatile String progress = "";
  static volatile boolean stop;

  private static double focal35Mm(Context app, Uri selected) {
    // Only the explicit 35mm-equivalent tag is useful without a known sensor size.
    try (InputStream source = app.getContentResolver().openInputStream(selected)) {
      if (source == null) return Double.NaN;
      ExifInterface exif = new ExifInterface(source);
      return exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, Double.NaN);
    } catch (Exception e) {
      return Double.NaN;
    }
  }

  static synchronized boolean start(Context app, File d, ArrayList<Uri> uris) {
    if (current != null) return false;
    current = d;
    stop = false;
    progress = "Preparing selected photos";
    ProjectStore.changed(app, d);
    new Thread(
            () -> {
              int accepted = 0, skipped = 0, duplicates = 0, idx = ProjectStore.nextFrame(d);
              String reason = "";
              try {
                ProjectStore.patch(
                    d, "importProcess", ProjectStore.PROCESS, "stage", "Importing selected photos");
                File dir = new File(d, "frames");
                if (!dir.isDirectory() && !dir.mkdirs())
                  throw new IOException("Could not open the frames folder.");
                Set<String> importedHashes = new HashSet<>();
                for (File old : ProjectStore.frames(d)) {
                  // Imported frame records are intentionally small. Avoid parsing raw AR point
                  // clouds here.
                  if (old.length() > 4096) continue;
                  try {
                    String hash =
                        new JSONObject(
                                new String(
                                    Files.readAllBytes(old.toPath()), StandardCharsets.UTF_8))
                            .optString("importHash", "");
                    if (!hash.isEmpty()) importedHashes.add(hash);
                  } catch (Exception ignored) {
                  }
                }
                for (int i = 0; i < uris.size() && !stop; i++) {
                  if (dir.getUsableSpace() < 48L * 1024 * 1024) {
                    reason = "Storage is nearly full.";
                    break;
                  }
                  progress = "Copying photo " + (i + 1) + " of " + uris.size();
                  ProjectStore.changed(app, d);
                  Uri u = uris.get(i);
                  if (!"content".equals(u.getScheme())) {
                    skipped++;
                    continue;
                  }
                  String key = String.format(Locale.ROOT, "%05d", idx);
                  File rgb = new File(dir, key + ".jpg"),
                      rgbTemp = new File(dir, "." + key + ".jpg.tmp"),
                      meta = new File(dir, key + ".json"),
                      metaTemp = new File(dir, "." + key + ".json.tmp");
                  Bitmap bmp = null;
                  boolean committed = false;
                  try {
                    if (rgb.exists() || meta.exists())
                      throw new IOException("A filename is already in use.");
                    bmp =
                        ImageDecoder.decodeBitmap(
                            ImageDecoder.createSource(app.getContentResolver(), u),
                            (decoder, info, source) -> {
                              int width = info.getSize().getWidth(),
                                  height = info.getSize().getHeight();
                              if (width < 32 || height < 32)
                                throw new IllegalArgumentException("Image too small");
                              float scale = Math.min(1f, 2304f / Math.max(width, height));
                              decoder.setTargetSize(
                                  Math.max(1, Math.round(width * scale)),
                                  Math.max(1, Math.round(height * scale)));
                              decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                              decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB));
                            });
                    if (stop) break;
                    MessageDigest fingerprint = MessageDigest.getInstance("SHA-256");
                    try (FileOutputStream s = new FileOutputStream(rgbTemp);
                        DigestOutputStream bytes = new DigestOutputStream(s, fingerprint)) {
                      if (!bmp.compress(Bitmap.CompressFormat.JPEG, 93, bytes))
                        throw new IOException("Could not encode photo.");
                      s.getFD().sync();
                    }
                    String hash =
                        android.util.Base64.encodeToString(
                            fingerprint.digest(), android.util.Base64.NO_WRAP);
                    if (importedHashes.contains(hash)) {
                      duplicates++;
                      continue;
                    }
                    JSONObject j =
                        new JSONObject()
                            .put("width", bmp.getWidth())
                            .put("height", bmp.getHeight())
                            .put("source", "import")
                            .put("importHash", hash);
                    // ImageDecoder has already normalized orientation and dimensions. Diagonal
                    // scale
                    // is invariant to quarter-turn rotation and uses the committed working-copy
                    // size.
                    double[] k =
                        FocalEstimate.from35mm(focal35Mm(app, u), bmp.getWidth(), bmp.getHeight());
                    if (k != null) {
                      org.json.JSONArray values = new org.json.JSONArray();
                      for (double n : k) values.put(n);
                      j.put("intrinsics", values)
                          .put("intrinsicsApproximate", true)
                          .put("intrinsicsSource", "exif-35mm-equivalent");
                    }
                    try (FileOutputStream s = new FileOutputStream(metaTemp)) {
                      s.write(j.toString().getBytes(StandardCharsets.UTF_8));
                      s.getFD().sync();
                    }
                    Files.move(rgbTemp.toPath(), rgb.toPath(), StandardCopyOption.ATOMIC_MOVE);
                    Files.move(metaTemp.toPath(), meta.toPath(), StandardCopyOption.ATOMIC_MOVE);
                    importedHashes.add(hash);
                    committed = true;
                    idx++;
                    accepted++;
                  } catch (Exception e) {
                    skipped++;
                    idx++;
                    if (reason.isEmpty()) reason = "Some items were unreadable or unsupported.";
                  } finally {
                    if (bmp != null) bmp.recycle();
                    if (!committed) {
                      rgbTemp.delete();
                      metaTemp.delete();
                      if (rgb.exists() && !meta.exists()) rgb.delete();
                    }
                  }
                }
              } catch (OutOfMemoryError e) {
                reason = "The device ran short of memory. Try a smaller batch.";
              } catch (Exception e) {
                reason = ProjectStore.message(e);
              } finally {
                String summary =
                    (stop ? "Stopped. " : "")
                        + accepted
                        + " photo"
                        + (accepted == 1 ? "" : "s")
                        + " imported."
                        + (duplicates > 0
                            ? " "
                                + duplicates
                                + (duplicates == 1 ? " duplicate" : " duplicates")
                                + " ignored."
                            : "")
                        + (skipped > 0 ? " " + skipped + " skipped." : "")
                        + (reason.isEmpty() ? "" : " " + reason);
                try {
                  JSONObject j = ProjectStore.read(d);
                  ProjectStore.patch(
                      d,
                      "stage",
                      summary,
                      "status",
                      accepted > 0 ? "draft" : j.optString("status", "draft"),
                      "importProcess",
                      null);
                } catch (Exception ignored) {
                }
                progress = "";
                current = null;
                ProjectStore.changed(app, d);
              }
            },
            "private-photo-import")
        .start();
    return true;
  }
}
