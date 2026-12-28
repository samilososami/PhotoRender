package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.*;
import java.util.*;
import javax.imageio.ImageIO;

/**
 * Runs the product's unmodified pure-Java geometry and native OpenCV SfM on RGB images alone.
 * Android decoding, neural inference, device resource guard and service are not tested.
 */
public final class UniqueObjectFixture {
  static int[] rgb(BufferedImage im) {
    return im.getRGB(0, 0, im.getWidth(), im.getHeight(), null, 0, im.getWidth());
  }

  static byte[] gray(int[] pixels) {
    byte[] out = new byte[pixels.length];
    for (int i = 0; i < out.length; i++) {
      int p = pixels[i];
      out[i] = (byte) ((77 * (p >> 16 & 255) + 150 * (p >> 8 & 255) + 29 * (p & 255)) >> 8);
    }
    return out;
  }

  public static void main(String[] args) throws Exception {
    if (args.length != 2)
      throw new IllegalArgumentException("Expected RGB-only scan folder and output folder");
    System.loadLibrary(org.opencv.core.Core.NATIVE_LIBRARY_NAME);
    File[] input = new File(args[0], "frames").listFiles((dir, n) -> n.matches("[0-9]+\\.jpg"));
    if (input == null || input.length < 3) throw new IOException("No complete RGB-only fixture");
    Arrays.sort(input, Comparator.comparing(File::getName));
    File out = new File(args[1]);
    if (out.exists()) throw new IOException("Refusing to overwrite result folder");
    if (!out.mkdirs()) throw new IOException("Cannot create output folder");
    long begin = System.nanoTime();
    ArrayList<View> views = new ArrayList<>();
    try (ReconSfm sfm = new ReconSfm(false, 1)) {
      for (File f : input) {
        BufferedImage im = ImageIO.read(f);
        int w0 = im.getWidth(), h0 = im.getHeight();
        float scale = Math.min(1, 200f / Math.max(w0, h0));
        int w = Math.round(w0 * scale), h = Math.round(h0 * scale);
        BufferedImage sm = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = sm.createGraphics();
        g.setRenderingHint(
            RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(im, 0, 0, w, h, null);
        g.dispose();
        double focal = .9 * Math.max(w0, h0);
        // No known pose, focal calibration, depth, feature points or truth mesh supplied.
        View v =
            new View(
                f.getName(),
                w,
                h,
                rgb(sm),
                rescale(new double[] {focal, focal, (w0 - 1) / 2., (h0 - 1) / 2.}, w0, h0, w, h));
        sfm.add(v, w0, h0, gray(rgb(im)));
        views.add(v);
      }
      sfm.register((n, s) -> System.out.println(s), () -> {});
    }
    views.removeIf(v -> v.r == null);
    int registered = views.size();
    System.out.println("Registered " + registered + "/" + input.length + " RGB views.");
    for (View v : views) ReconStereo.estimate(v, views, false, () -> {});
    int[] obs = verify(views, () -> {});
    ArrayList<View> usable = new ArrayList<>();
    for (View v : views) if (v.valid(NEURAL) >= 40) usable.add(v);
    if (usable.size() < requiredPhotoViews(input.length) || obs[0] < 80)
      throw new IOException("Insufficient supported stereo surfaces");
    ReconVolume vol = new ReconVolume(usable, false, true);
    for (View v : usable) vol.integrate(v, () -> {});
    ReconVolume.Mesh mesh = vol.surface(() -> {});
    mesh.write(new File(out, "model.ply"), false, () -> {});
    try (PrintWriter pw =
        new PrintWriter(new File(out, "result.json"), java.nio.charset.StandardCharsets.UTF_8)) {
      pw.printf(
          Locale.ROOT,
          "{\n"
              + "\"metric\":false,\n"
              + "\"method\":\"Photo-only SfM + stereo / host JVM\",\n"
              + "\"sourceFrames\":%d,\n"
              + "\"registeredFrames\":%d,\n"
              + "\"frames\":%d,\n"
              + "\"vertices\":%d,\n"
              + "\"faces\":%d,\n"
              + "\"measuredDepthSamples\":%d,\n"
              + "\"verifiedStereoSamples\":%d,\n"
              + "\"recoveredCameras\":[\n",
          input.length,
          registered,
          usable.size(),
          mesh.nv,
          mesh.nf,
          obs[SENSOR],
          obs[STEREO]);
      for (int i = 0; i < views.size(); i++) {
        View v = views.get(i);
        if (i > 0) pw.print(",\n");
        double[] pose = new double[16];
        for (int a = 0; a < 3; a++)
          for (int k = 0; k < 3; k++) pose[a * 4 + k] = v.r[a * 3 + k] * (a == 0 ? 1 : -1);
        for (int k = 0; k < 3; k++) pose[12 + k] = v.c[k];
        pose[15] = 1;
        pw.printf(
            Locale.ROOT,
            "{\"frame\":\"%s\",\"pose\":%s,\"width\":%d,\"height\":%d,\"intrinsics\":%s}",
            v.id,
            Arrays.toString(pose),
            v.w,
            v.h,
            Arrays.toString(v.k));
      }
      pw.print("\n]}\n");
    }
    System.out.printf(
        Locale.ROOT,
        "%d vertices / %d faces / %d verified stereo samples in %.2fs wall clock%n",
        mesh.nv,
        mesh.nf,
        obs[STEREO],
        (System.nanoTime() - begin) / 1e9);
  }
}
