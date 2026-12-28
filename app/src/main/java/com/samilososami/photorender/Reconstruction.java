package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.opencv.android.OpenCVLoader;

/**
 * Offline reconstruction entry point. Never writes the project manifest or edits original photos.
 */
public final class Reconstruction {
  public interface Progress {
    void update(int percent, String stage);

    boolean cancelled();
  }

  private Reconstruction() {}

  static class Meta {
    File jpg;
    JSONObject json;
    String session;
    double[] pose, k;
    int w, h;
    View view;
  }

  static void stop(Progress p) throws InterruptedIOException {
    if (Thread.currentThread().isInterrupted() || p.cancelled())
      throw new InterruptedIOException("Reconstruction cancelled.");
  }

  static void note(Progress p, int n, String s) throws InterruptedIOException {
    stop(p);
    p.update(n, s);
  }

  static JSONObject json(File f) throws Exception {
    if (!f.isFile() || f.length() > 1024L * 1024)
      throw new IOException("Missing or unreadable scan metadata.");
    return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
  }

  static double[] arr(JSONArray a, int n) {
    if (a == null || a.length() != n) return null;
    double[] out = new double[n];
    for (int i = 0; i < n; i++) {
      out[i] = a.optDouble(i, Double.NaN);
      if (!Double.isFinite(out[i])) return null;
    }
    return out;
  }

  static boolean rigid(double[] p) {
    if (p == null
        || Math.abs(p[15] - 1) > .0005
        || Math.abs(p[3]) + Math.abs(p[7]) + Math.abs(p[11]) > .003) return false;
    for (int a : new int[] {0, 4, 8}) {
      if (Math.abs(dot(p, a, p, a) - 1) > .015) return false;
      for (int b : new int[] {0, 4, 8})
        if (a != b && Math.abs(dot(p, a, p, b)) > .012) return false;
    }
    double det =
        p[0] * (p[5] * p[10] - p[6] * p[9])
            - p[4] * (p[1] * p[10] - p[2] * p[9])
            + p[8] * (p[1] * p[6] - p[2] * p[5]);
    return det > .97
        && det < 1.03
        && Math.max(Math.max(Math.abs(p[12]), Math.abs(p[13])), Math.abs(p[14])) < 3000;
  }

  static boolean camera(double[] k, int w, int h) {
    return k != null
        && k[0] >= w * .12
        && k[1] >= h * .12
        && k[0] < w * 12
        && k[1] < h * 12
        && k[2] > -.25 * w
        && k[2] < 1.25 * w
        && k[3] > -.25 * h
        && k[3] < 1.25 * h;
  }

  static File local(File dir, String name) throws IOException {
    if (name == null || name.isEmpty() || !name.matches("[a-zA-Z0-9._-]{1,120}"))
      throw new IOException("Invalid scan file name.");
    File f = new File(dir, name).getCanonicalFile();
    if (!dir.getCanonicalFile().equals(f.getParentFile()))
      throw new IOException("Invalid scan file path.");
    return f;
  }

  static Bitmap decode(File f, int longest, int width, int height) throws IOException {
    if (f.length() < 16 || f.length() > 80L * 1024 * 1024)
      throw new IOException("Invalid or oversized photo.");
    BitmapFactory.Options bounds = new BitmapFactory.Options();
    bounds.inJustDecodeBounds = true;
    BitmapFactory.decodeFile(f.getPath(), bounds);
    if (bounds.outWidth <= 1
        || bounds.outHeight <= 1
        || ((long) bounds.outWidth) * bounds.outHeight > 180000000L
        || bounds.outWidth != width
        || bounds.outHeight != height)
      throw new IOException("Photo dimensions do not match its stored calibration.");
    int s = 1;
    while (Math.max(width, height) / (s * 2) >= longest) s *= 2;
    BitmapFactory.Options opt = new BitmapFactory.Options();
    opt.inSampleSize = s;
    opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
    Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath(), opt);
    if (src == null) throw new IOException("Could not decode a saved photo.");
    int side = Math.max(src.getWidth(), src.getHeight());
    if (side <= longest) return src;
    int w = Math.max(2, Math.round(src.getWidth() * longest / (float) side)),
        h = Math.max(2, Math.round(src.getHeight() * longest / (float) side));
    Bitmap dst = Bitmap.createScaledBitmap(src, w, h, true);
    if (src != dst) src.recycle();
    return dst;
  }

  static View readView(Meta m, File frameDir, boolean detail, ReconSfm sfm) throws Exception {
    int raster = detail ? 256 : 200;
    Bitmap im = decode(m.jpg, sfm == null ? raster : (detail ? 900 : 740), m.w, m.h);
    int w0 = im.getWidth(), h0 = im.getHeight();
    Bitmap sm = null;
    try {
      float scale = Math.min(1, raster / (float) Math.max(w0, h0));
      int w = Math.max(2, Math.round(w0 * scale)), h = Math.max(2, Math.round(h0 * scale));
      if (w < 32 || h < 32)
        throw new IOException("Photo resolution is too small to recover stable geometry.");
      sm = Bitmap.createScaledBitmap(im, w, h, true);
      int[] px = new int[w * h];
      sm.getPixels(px, 0, w, 0, 0, w, h);
      double[] k = m.k;
      if (k == null) {
        double focal = .90 * Math.max(m.w, m.h);
        k = new double[] {focal, focal, (m.w - 1) * .5, (m.h - 1) * .5};
      }
      View v = new View(m.jpg.getName(), w, h, px, rescale(k, m.w, m.h, w, h));
      m.view = v;
      if (m.pose != null && sfm == null) {
        v.ar(m.pose);
        v.target = arr(m.json.optJSONArray("target"), 3);
        JSONArray features = m.json.optJSONArray("points");
        if (features != null)
          for (int i = 0; i < Math.min(1024, features.length()); i++) {
            double[] p = arr(features.optJSONArray(i), 4);
            if (p != null && p[3] >= .35) v.feature(p);
          }
        if (m.json.has("depthFile")) depth(m.json, frameDir, v);
      }
      if (sfm != null) {
        v.displayRotation = photoDisplayRotation(m.json.opt("source"), m.json.opt("displayRotationDegrees"));
        int[] colors = new int[w0 * h0];
        im.getPixels(colors, 0, w0, 0, 0, w0, h0);
        byte[] g = new byte[colors.length];
        for (int i = 0; i < g.length; i++) {
          int p = colors[i];
          g[i] = (byte) ((77 * (p >> 16 & 255) + 150 * (p >> 8 & 255) + 29 * (p & 255)) >> 8);
        }
        sfm.add(v, w0, h0, g);
      }
      return v;
    } finally {
      if (sm != null && sm != im) sm.recycle();
      im.recycle();
    }
  }

  static void depth(JSONObject m, File dir, View a) throws Exception {
    int dw = m.optInt("depthWidth"), dh = m.optInt("depthHeight");
    if (dw <= 1 || dh <= 1 || dw * 1L * dh > 4500000)
      throw new IOException("Invalid depth raster dimensions.");
    double[] k = arr(m.optJSONArray("depthIntrinsics"), 4);
    if (!camera(k, dw, dh))
      throw new IOException("A recorded depth frame is missing its alignment calibration.");
    a.depthSource = m.optString("depthSource", "");
    File depth = local(dir, m.optString("depthFile"));
    if (depth.length() != dw * 2L * dh)
      throw new IOException("A recorded depth frame is incomplete.");
    byte[] raw = Files.readAllBytes(depth.toPath()), conf = null;
    if (m.has("confidenceFile")) {
      File f = local(dir, m.getString("confidenceFile"));
      if (f.length() != dw * 1L * dh)
        throw new IOException("A depth confidence frame is incomplete.");
      conf = Files.readAllBytes(f.toPath());
    }
    int[] mx = new int[a.w];
    for (int x = 0; x < a.w; x++)
      mx[x] = (int) Math.floor((x - a.k[2]) / a.k[0] * k[0] + k[2] + .5);
    for (int y = 0; y < a.h; y++) {
      int yy = (int) Math.floor((y - a.k[3]) / a.k[1] * k[1] + k[3] + .5);
      if (yy < 0 || yy >= dh) continue;
      for (int x = 0; x < a.w; x++) {
        int xx = mx[x];
        if (xx < 0 || xx >= dw) continue;
        int j = xx + yy * dw;
        if (conf != null && (conf[j] & 255) < 60) continue;
        int mm = (raw[j * 2] & 255) | ((raw[j * 2 + 1] & 255) << 8);
        if (mm < 100 || mm > 10000) continue;
        int i = y * a.w + x;
        a.z[i] = mm * .001f;
        a.support[i] = (byte) depthSupport(a.depthSource);
      }
    }
  }

  static void commit(File from, File to) throws IOException {
    Files.move(
        from.toPath(),
        to.toPath(),
        StandardCopyOption.ATOMIC_MOVE,
        StandardCopyOption.REPLACE_EXISTING);
  }

  public static void run(Context context, File scanDir, String quality, Progress progress)
      throws Exception {
    run(context, scanDir, quality, progress, true);
  }

  // Package-private instrumentation ablation only; there is no remote or intent-selectable mode.
  static void run(
      Context context, File scanDir, String quality, Progress progress, boolean useNeural)
      throws Exception {
    run(context, scanDir, quality, progress, useNeural, ReconNeural.DEFAULT);
  }

  static void run(
      Context context,
      File scanDir,
      String quality,
      Progress progress,
      boolean useNeural,
      String modelKey)
      throws Exception {
    run(context, scanDir, quality, progress, useNeural, modelKey, -1);
  }

  static void run(
      Context context,
      File scanDir,
      String quality,
      Progress progress,
      boolean useNeural,
      String modelKey,
      int qaNeuralCap)
      throws Exception {
    run(context, scanDir, quality, progress, useNeural, modelKey, qaNeuralCap, true);
  }

  static void run(
      Context context,
      File scanDir,
      String quality,
      Progress progress,
      boolean useNeural,
      String modelKey,
      int qaNeuralCap,
      boolean refineColor)
      throws Exception {
    if (!"midas".equals(modelKey) && !"dav2".equals(modelKey))
      throw new IllegalArgumentException("Invalid depth model.");
    if (!ReconNeural.DEFAULT.equals(modelKey)
        && (context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)
            == 0)
      throw new IllegalArgumentException(
          "Alternative depth models are restricted to debug instrumentation.");
    Objects.requireNonNull(context);
    Objects.requireNonNull(progress);
    File root = new File(context.getFilesDir(), "scans").getCanonicalFile();
    File d = scanDir.getCanonicalFile();
    if (!d.toPath().startsWith(root.toPath()) || d.equals(root) || !d.isDirectory())
      throw new IOException("Scan is not in this app's private library.");
    File frames = new File(d, "frames").getCanonicalFile();
    if (!d.equals(frames.getParentFile())) throw new IOException("Invalid scan frame path.");
    File[] files = frames.listFiles((dir, n) -> n.matches("[a-zA-Z0-9_-]+\\.json"));
    if (files == null || files.length < 2)
      throw new IOException("Add more overlapping frames before reconstruction.");
    if (files.length > 4000)
      throw new IOException(
          "Too many frames in one project. Split this capture into smaller scans.");
    Arrays.sort(files, Comparator.comparing(File::getName));
    boolean detail = "detail".equals(quality), object = true;
    File project = new File(d, "project.json");
    String requestedSource = "auto";
    if (project.isFile()) {
      JSONObject plan = json(project);
      object = !"room".equals(plan.optString("mode"));
      requestedSource = plan.optString("reconstructionSource", "auto");
    }
    ReconResources resources = new ReconResources(context);
    boolean requestedDetail = detail;
    final Tick tick =
        () -> {
          stop(progress);
          resources.checkSafe();
        };
    ArrayList<String> warnings = new ArrayList<>();
    int bad = 0, unknownOrigin = 0;
    if (detail && resources.small()) {
      detail = false;
      warnings.add("Balanced resolution was used to fit this phone's memory budget.");
    }
    ArrayList<Meta> allPhotos = new ArrayList<>(), untracked = new ArrayList<>();
    LinkedHashMap<String, ArrayList<Meta>> groups = new LinkedHashMap<>();
    note(progress, 1, "Checking saved frames");
    for (File ff : files) {
      tick.run();
      try {
        JSONObject j = json(local(frames, ff.getName()));
        Meta m = new Meta();
        m.json = j;
        m.w = j.getInt("width");
        m.h = j.getInt("height");
        m.jpg = local(frames, ff.getName().replaceFirst("\\.json$", ".jpg"));
        if (m.w < 32 || m.h < 32 || !m.jpg.isFile()) {
          bad++;
          continue;
        }
        m.k = arr(j.optJSONArray("intrinsics"), 4);
        if (!camera(m.k, m.w, m.h)) m.k = null;
        m.pose = arr(j.optJSONArray("pose"), 16);
        allPhotos.add(m);
        if (!rigid(m.pose) || m.k == null) {
          m.pose = null;
        }
        if (m.pose == null) {
          untracked.add(m);
          continue;
        }
        m.session = ReconSelection.sessionId(j.opt("sessionId"));
        if (m.session == null) {
          m.pose = null;
          untracked.add(m);
          unknownOrigin++;
          continue;
        }
        groups.computeIfAbsent(m.session, k -> new ArrayList<>()).add(m);
      } catch (Exception e) {
        bad++;
      }
    }
    if (bad > 0) warnings.add(bad + " incomplete or invalid frame(s) were skipped.");
    if (unknownOrigin > 0)
      warnings.add(
          unknownOrigin
              + " saved pose(s) lacked an identifiable tracking origin. Their RGB photographs are"
              + " available in photo-only mode; the saved poses and depth maps are ignored.");
    LinkedHashMap<String, Integer> groupCounts = new LinkedHashMap<>();
    for (Map.Entry<String, ArrayList<Meta>> e : groups.entrySet())
      groupCounts.put(e.getKey(), e.getValue().size());
    String resolvedSource =
        ReconSelection.resolve(requestedSource, allPhotos.size(), untracked.size(), groupCounts);
    boolean tracked = resolvedSource.startsWith("tracked:");
    List<Meta> chosen = tracked ? groups.get(resolvedSource.substring(8)) : allPhotos;
    // Explicit RGB-only choice discards even valid saved poses before opening any frame.
    // readView independently guards all AR-only inputs against use with SfM.
    for (Meta m : chosen) m.pose = ReconSelection.poseForSource(resolvedSource, m.pose);
    int skippedSource = allPhotos.size() - chosen.size();
    if (skippedSource > 0)
      warnings.add(
          skippedSource
              + " valid RGB frames belonged to a different source and were not selected.");
    if (!tracked && !groups.isEmpty())
      warnings.add(
          "Photo-only source uses all RGB frames; saved tracking poses and depth maps are"
              + " intentionally ignored.");
    int selected = detail ? (tracked ? 64 : 48) : (tracked ? 48 : 36);
    if (resources.small()) selected = Math.min(selected, 28);
    ArrayList<Meta> key = new ArrayList<>();
    if (chosen.size() <= selected) key.addAll(chosen);
    else {
      for (int i = 0; i < selected; i++)
        key.add(chosen.get((int) Math.round(i * (chosen.size() - 1.) / (selected - 1))));
      warnings.add("Evenly spaced keyframes limited memory use on this device.");
    }
    ArrayList<View> views = new ArrayList<>();
    ReconSfm sfm = null;
    boolean approx = false;
    int count = 0;
    try {
      if (!tracked) {
        try {
          if (!OpenCVLoader.initLocal()) throw new IOException("OpenCV could not initialise.");
          sfm = new ReconSfm(detail, resources.threads());
        } catch (LinkageError e) {
          throw new IOException("This device could not load the offline photo matcher.", e);
        }
      }
      for (Meta m : key) {
        note(
            progress,
            2 + 13 * count / key.size(),
            tracked
                ? "Reading calibrated views " + (count + 1) + " / " + key.size()
                : "Finding image features " + (count + 1) + " / " + key.size());
        try {
          View v = readView(m, frames, detail, sfm);
          if (!tracked && (m.k == null || m.json.optBoolean("intrinsicsApproximate", false)))
            approx = true;
          views.add(v);
        } catch (InterruptedIOException interrupted) {
          throw interrupted;
        } catch (IOException corrupt) {
          warnings.add(m.jpg.getName() + " was not used: " + corrupt.getMessage());
        }
        count++;
      }
      if (views.size() < (tracked ? 2 : 3))
        throw new IOException("Too few complete calibrated views or overlapping photos remain.");
      if (!tracked) {
        note(progress, 16, "Matching features and estimating camera poses");
        final int total = views.size();
        int registered = sfm.register((n, s) -> note(progress, 16 + 12 * n / total, s), tick);
        views.removeIf(v -> v.r == null);
        warnings.add(
            (registered < key.size() ? "Partial reconstruction: " : "Photo-only reconstruction: ")
                + registered
                + " of "
                + key.size()
                + " tested camera views registered from "
                + files.length
                + " supplied frames. Coordinates are relative, not metres.");
        if (registered < key.size() * .6)
          warnings.add(
              "Only the connected, verified region is present. Repeated patterns or low texture can"
                  + " prevent reliable registration. This is not a full orbit.");
        if (approx)
          warnings.add(
              "Some photo lens parameters were estimated from metadata or image dimensions; shape"
                  + " and proportions may be distorted.");
      }
    } finally {
      if (sfm != null) sfm.close();
    }
    double base = 0;
    for (View a : views) for (View b : views) base = Math.max(base, distance(a.c, b.c));
    if (base < (tracked ? .017 : .005))
      throw new IOException(
          "No usable camera translation. Walk around the subject, not just turn the camera in"
              + " place.");
    ReconStereoChallenge.Result estimatedChallenge = new ReconStereoChallenge.Result();
    if (tracked && ReconStereoChallenge.hasDenseEstimates(views)) {
      note(progress, 28, "Cross-checking estimated depth against photographs");
      estimatedChallenge = ReconStereoChallenge.check(views, resources.reduced() ? 4 : 6, tick);
    }
    int stereo = 0;
    for (int k = 0; k < views.size(); k++) {
      View a = views.get(k);
      int valid = a.valid(SENSOR);
      if (valid < a.n * .055) {
        note(
            progress,
            28 + 22 * k / views.size(),
            "Testing stereo depth " + (k + 1) + " / " + views.size());
        if (ReconStereo.estimate(a, views, detail, tick) > 25) stereo++;
      }
    }
    note(progress, 50, "Calibrating offline neural depth");
    int neuralEvaluated = 0, neuralFit = 0, neuralLimit = resources.limit(detail, qaNeuralCap);
    boolean stoppedByResources = false;
    long inferenceNanos = 0;
    String backend = "not needed";
    ReconNeural nn = null;
    IdentityHashMap<View, Meta> sources = new IdentityHashMap<>();
    for (Meta m : key) if (m.view != null) sources.put(m.view, m);
    try {
      int[] order = spread(views.size());
      for (int t = 0; t < order.length; t++) {
        int i = order[t];
        View a = views.get(i);
        if (!useNeural) break;
        tick.run();
        neuralLimit = Math.min(neuralLimit, resources.limit(detail, qaNeuralCap));
        if (neuralEvaluated >= neuralLimit) break;
        float[] guide = ReconPrior.guide(a);
        if (guide == null) continue;
        String block = resources.neuralBlock("dav2".equals(modelKey));
        if (block != null) {
          warnings.add(
              block
                  + " Neural completion was skipped for remaining views; existing geometric"
                  + " observations were kept.");
          stoppedByResources = true;
          break;
        }
        note(
            progress,
            50 + 15 * t / views.size(),
            "Checking neural detail · photo " + (i + 1) + " / " + views.size());
        try {
          if (nn == null) nn = new ReconNeural(context, modelKey, resources.threads());
          Meta m = sources.get(a);
          Bitmap original = decode(m.jpg, nn.size, m.w, m.h);
          float[] pred;
          try {
            long started = System.nanoTime();
            pred = nn.infer(a, original);
            inferenceNanos += System.nanoTime() - started;
          } finally {
            original.recycle();
          }
          neuralEvaluated++;
          backend = nn.backend;
          ReconPrior.Fit fit = ReconPrior.fit(a, pred);
          if (fit != null && ReconPrior.complete(a, pred, fit, guide) > 0) neuralFit++;
        } catch (RuntimeException | IOException | LinkageError err) {
          warnings.add(
              "Neural completion stopped. Remaining views use measured or matched depth only.");
          break;
        }
      }
    } finally {
      if (nn != null) nn.close();
    }
    note(progress, 66, "Verifying depth between viewpoints");
    int[] obs = ReconScene.verify(views, tick);
    ArrayList<View> usable = new ArrayList<>();
    for (View a : views) if (a.valid(NEURAL) >= 40) usable.add(a);
    if (!tracked && usable.size() < requiredPhotoViews(key.size()))
      throw new IOException(
          "Only "
              + usable.size()
              + " of "
              + key.size()
              + " tested photos provided verified surface depth. Try tracked capture or add"
              + " distinct views with more overlap.");
    if (usable.size() < 2 || obs[0] < 80)
      throw new IOException(
          "Not enough depth agreed between different viewpoints. Use better lighting, more overlap"
              + " and a stationary textured subject.");
    note(progress, 70, "Sizing the fusion volume");
    resources.checkSafe();
    if (detail && ReconResources.heapRemaining() < 94 * ReconResources.MiB) {
      detail = false;
      warnings.add("A smaller fusion grid was used because available memory dropped.");
    }
    if (ReconResources.heapRemaining() < 42 * ReconResources.MiB)
      throw new IOException(
          "Not enough memory to build the surface safely. Original photos are safe; close other"
              + " apps or try a smaller Balanced scan.");
    ReconVolume vol = new ReconVolume(usable, detail, object);
    for (int i = 0; i < usable.size(); i++) {
      note(
          progress,
          71 + 18 * i / usable.size(),
          "Fusing surface " + (i + 1) + " / " + usable.size());
      vol.integrate(usable.get(i), tick);
    }
    if (obs[NEURAL] > 0) {
      note(progress, 89, "Adding supported neural detail");
      vol.freezeDirect();
      for (View a : usable) vol.integrate(a, tick, true);
    }
    note(progress, 90, "Extracting observed surfaces");
    ReconVolume.Mesh mesh = vol.surface(tick);
    String colorMethod = "Fused vertex RGB";
    int refinedColors = 0, colorValidationViews = 0;
    double colorBefore = 0, colorAfter = 0;
    // Keep the accepted, reproducible Balanced surface unchanged. High-resolution re-colouring
    // benefits only small tracked objects whose independent depth actually confirms alignment.
    if (refineColor
        && detail
        && object
        && tracked
        && usable.size() >= 7
        && obs[SENSOR] > 80
        && ReconResources.heapRemaining() > (14L + mesh.nv * 53L / 1048576L) * ReconResources.MiB
        && !resources.reduced()) {
      ReconColor color = new ReconColor(mesh, vol.vx);
      List<View> validationColors = new ArrayList<>();
      try {
        for (int i = 0; i < usable.size(); i++) {
          tick.run();
          if (i % 5 == 2 || (usable.size() < 10 && i == usable.size() - 1)) {
            validationColors.add(usable.get(i));
            continue;
          }
          note(progress, 91 + i * 2 / usable.size(), "Checking source photograph colours");
          View v = usable.get(i);
          Meta m = sources.get(v);
          Bitmap original = decode(m.jpg, 768, m.w, m.h);
          try {
            int w = original.getWidth(), h = original.getHeight();
            int[] rgb = new int[w * h];
            original.getPixels(rgb, 0, w, 0, 0, w, h);
            color.offer(v, new ReconColor.Image(w, h, rgb), tick);
          } finally {
            original.recycle();
          }
        }
        note(progress, 93, "Validating fine colour against other views");
        for (View v : validationColors) {
          tick.run();
          Meta m = sources.get(v);
          Bitmap original = decode(m.jpg, 768, m.w, m.h);
          try {
            int w = original.getWidth(), h = original.getHeight();
            int[] rgb = new int[w * h];
            original.getPixels(rgb, 0, w, 0, 0, w, h);
            color.validate(v, new ReconColor.Image(w, h, rgb), tick);
          } finally {
            original.recycle();
          }
        }
        if (!resources.reduced()) {
          colorValidationViews = color.validationViews();
          colorBefore = color.beforeError();
          colorAfter = color.afterError();
          refinedColors = color.apply();
          if (refinedColors > 0) colorMethod = "Depth-verified source reprojection (up to 768px)";
        }
      } catch (InterruptedIOException interrupted) {
        throw interrupted;
      } catch (IOException | RuntimeException invalidColor) {
        // A corrupt colour source does not invalidate already verified geometry.
        tick.run();
      }
    }
    int rawSamples = 0, physicalSamples = 0, syntheticSamples = 0, unknownDepthSamples = 0;
    for (View v : views)
      for (byte b : v.support) {
        if (b == SENSOR) {
          if ("arcore-raw".equals(v.depthSource)) rawSamples++;
          else if ("physical".equals(v.depthSource)) physicalSamples++;
          else if ("synthetic-reference".equals(v.depthSource)) syntheticSamples++;
        } else if (b == SMOOTHED && !"arcore-automatic".equals(v.depthSource))
          unknownDepthSamples++;
      }
    String method =
        tracked
            ? (obs[SENSOR] > 0
                ? "Tracked RGB-D"
                : obs[SMOOTHED] > 0 ? "Tracked estimated RGB-D" : "Tracked multi-view stereo")
            : "Photo-only structure from motion + stereo";
    if (tracked && obs[SENSOR] > 0 && obs[SMOOTHED] > 0) method += " + smoothed depth";
    if (tracked && (obs[SENSOR] > 0 || obs[SMOOTHED] > 0) && obs[STEREO] > 0) method += " + stereo";
    if (obs[SMOOTHED] > 0)
      warnings.add(
          "Smoothed or unlabeled depth is estimated; it contributes less fusion weight and"
              + " cannot validate neural depth or fine colour independently.");
    if (unknownDepthSamples > 0)
      warnings.add("Depth without recognized provenance was treated as estimated, not measured.");
    if (vol.neuralVoxels > 0)
      method += " + calibrated " + ("dav2".equals(modelKey) ? "Depth Anything V2" : "MiDaS");
    method += " / TSDF";
    warnings.add("Only observed surfaces are reconstructed; holes and open boundaries can remain.");
    if (!tracked || obs[NEURAL] > 0 || obs[SMOOTHED] > 0)
      warnings.add("Estimated depth is approximate; not for precision measurement.");
    JSONObject result =
        new JSONObject()
            .put("vertices", mesh.nv)
            .put("faces", mesh.nf)
            .put("colorMethod", colorMethod)
            .put("refinedColorVertices", refinedColors)
            .put("colorValidationViews", colorValidationViews)
            .put("colorValidationBaselineMAE", colorBefore)
            .put("colorValidationProposedMAE", colorAfter)
            .put("method", method)
            .put("metric", tracked)
            .put("frames", usable.size())
            .put("sourceFrames", files.length)
            .put("reconstructionSource", resolvedSource)
            .put("selectedFrames", chosen.size())
            .put("testedFrames", key.size())
            .put("skippedSourceFrames", skippedSource)
            .put("skippedFrames", files.length - usable.size())
            .put("registeredFrames", views.size())
            .put("quality", detail ? "detail" : "balanced")
            .put("requestedQuality", requestedDetail ? "detail" : "balanced")
            .put("voxelSize", vol.vx)
            .put("volumeDimensions", new JSONArray().put(vol.nx).put(vol.ny).put(vol.nz))
            .put("measuredDepthSamples", obs[SENSOR])
            .put("rawDepthSamples", rawSamples)
            .put("physicalDepthSamples", physicalSamples)
            .put("syntheticReferenceDepthSamples", syntheticSamples)
            .put("legacyOrPhysicalDepthSamples", physicalSamples)
            .put("unlabeledEstimatedDepthSamples", unknownDepthSamples)
            .put("unknownTrackingOriginFrames", unknownOrigin)
            .put("smoothedDepthSamples", obs[SMOOTHED])
            .put("estimatedDepthChallengeViews", estimatedChallenge.tested)
            .put("estimatedDepthChallengeVerifiedStereoSamples", estimatedChallenge.verified)
            .put("estimatedDepthChallengeConflictingViews", estimatedChallenge.conflictingViews)
            .put("verifiedStereoSamples", obs[STEREO])
            .put("verifiedNeuralSamples", obs[NEURAL])
            .put("multiViewAgreements", obs[0])
            .put("neuralFramesEvaluated", neuralEvaluated)
            .put("neuralFramesCalibrated", neuralFit)
            .put("neuralBackend", backend)
            .put("neuralModel", modelKey)
            .put("neuralInferenceMilliseconds", Math.round(inferenceNanos / 1e6))
            .put("neuralFramesBudget", neuralLimit)
            .put("neuralStoppedForResources", stoppedByResources)
            .put("neuralEnabled", useNeural)
            .put("neuralAddedVoxels", vol.neuralVoxels)
            .put("stereoFrames", stereo)
            .put("warnings", new JSONArray(warnings));
    if (!tracked) {
      JSONArray cameras = new JSONArray();
      for (View v : views) {
        // Estimated pose, NOT an invented metric pose. Publish the exact pinhole calibration
        // of our working raster so reconstructions can be evaluated against held-out cameras.
        JSONArray pose = new JSONArray(), intrinsics = new JSONArray();
        for (int axis = 0; axis < 3; axis++) {
          for (int k = 0; k < 3; k++) pose.put(v.r[axis * 3 + k] * (axis == 0 ? 1 : -1));
          pose.put(0.0);
        }
        for (double x : v.c) pose.put(x);
        pose.put(1.0);
        for (double x : v.k) intrinsics.put(x);
        cameras.put(
            new JSONObject()
                .put("frame", v.id)
                .put("pose", pose)
                .put("width", v.w)
                .put("height", v.h)
                .put("intrinsics", intrinsics));
      }
      result.put("recoveredCameras", cameras);
    }
    File ply = File.createTempFile(".mesh-", ".tmp", d), res = null;
    try {
      res = File.createTempFile(".result-", ".tmp", d);
      note(progress, 95, "Writing indexed colour mesh");
      mesh.write(ply, tracked, tick);
      Files.write(res.toPath(), (result.toString(2) + "\n").getBytes(StandardCharsets.UTF_8));
      tick.run();
      commit(ply, new File(d, "model.ply"));
      commit(res, new File(d, "result.json"));
      progress.update(100, "Mesh ready");
    } finally {
      ply.delete();
      if (res != null) res.delete();
    }
  }
}
