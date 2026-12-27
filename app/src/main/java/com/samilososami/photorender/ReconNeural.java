package com.samilososami.photorender;

import static com.samilososami.photorender.ReconScene.*;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import java.io.*;
import java.nio.*;
import java.nio.channels.FileChannel;
import java.security.*;
import java.util.Arrays;
import java.util.Locale;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.gpu.CompatibilityList;
import org.tensorflow.lite.gpu.GpuDelegate;

/**
 * Offline neural inverse depth. Raw prediction is never used without independent calibration,
 * bounded local hole support, cross-view checking, and read-only measured TSDF precedence.
 */
final class ReconNeural implements AutoCloseable {
  static final String DEFAULT = "midas";
  final int size, threads;
  final boolean dav2;
  private final String filename;
  private Interpreter net;
  private GpuDelegate gpu;
  private final MappedByteBuffer model;
  private final ByteBuffer input, output;
  private final float[] raw;
  private final int[] pixels;
  String backend = "CPU";

  ReconNeural(Context ctx, String key, int threads) throws IOException {
    this.threads = threads;
    if (!"dav2".equals(key) && !"midas".equals(key))
      throw new IOException("Unknown local depth model.");
    dav2 = "dav2".equals(key);
    size = dav2 ? 518 : 256;
    filename = dav2 ? "depth_anything_v2_small.tflite" : "midas_v21_small.tflite";
    model =
        load(
            ctx,
            filename,
            dav2
                ? "83c522c1de290937b67b39e5bdce7de17d93f395d7d2df78e9b7ed1c61b23a53"
                : "93d871071edff1218973ce25ee27ce95ccd20450c70a55e1b89efa3f5a772cdd");
    int n = size * size;
    input = ByteBuffer.allocateDirect(n * 12).order(ByteOrder.nativeOrder());
    output = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder());
    raw = new float[n];
    pixels = new int[n];
    try {
      try (CompatibilityList list = new CompatibilityList()) {
        if (list.isDelegateSupportedOnThisDevice()) {
          gpu = new GpuDelegate(list.getBestOptionsForThisDevice());
          net =
              new Interpreter(
                  model, new Interpreter.Options().addDelegate(gpu).setNumThreads(threads));
          backend = "GPU";
        }
      }
    } catch (RuntimeException | LinkageError ignored) {
      close();
    }
    if (net == null) cpu();
    if (!Arrays.equals(net.getInputTensor(0).shape(), new int[] {1, size, size, 3})
        || net.getOutputTensor(0).numElements() != n) {
      close();
      throw new IOException("Local depth model tensor dimensions do not match.");
    }
  }

  static MappedByteBuffer load(Context ctx, String filename, String digest) throws IOException {
    try (AssetFileDescriptor fd = ctx.getAssets().openFd("reconstruction/" + filename);
        FileInputStream f = new FileInputStream(fd.getFileDescriptor())) {
      return f.getChannel()
          .map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength());
    } catch (FileNotFoundException missing) {
      // Identical binary under test without shipping two weights. Never imports models from
      // an intent, a public directory, SAF or the network. Release builds have no file fallback.
      if ((ctx.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) throw missing;
      File file = new File(new File(ctx.getFilesDir(), "reconstruction-qa-models"), filename);
      if (!file.isFile()) throw missing;
      try (FileInputStream f = new FileInputStream(file)) {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] b = new byte[65536];
        int n;
        while ((n = f.read(b)) != -1) sha.update(b, 0, n);
        StringBuilder sb = new StringBuilder();
        for (byte x : sha.digest()) sb.append(String.format(Locale.ROOT, "%02x", x & 255));
        if (!digest.contentEquals(sb)) throw new IOException("Test model checksum mismatch.");
        return f.getChannel().map(FileChannel.MapMode.READ_ONLY, 0, file.length());
      } catch (NoSuchAlgorithmException e) {
        throw new IOException(e);
      }
    }
  }

  void cpu() {
    backend = "CPU";
    net =
        new Interpreter(
            model, new Interpreter.Options().setNumThreads(threads).setUseXNNPACK(true));
  }

  float[] infer(View v, Bitmap original) {
    Bitmap scaled = Bitmap.createScaledBitmap(original, size, size, true);
    scaled.getPixels(pixels, 0, size, 0, 0, size, size);
    if (scaled != original) scaled.recycle();
    input.rewind();
    if (dav2) {
      for (int p : pixels) {
        input.putFloat((p >> 16 & 255) / 255f);
        input.putFloat((p >> 8 & 255) / 255f);
        input.putFloat((p & 255) / 255f);
      }
    } else {
      for (int p : pixels) {
        input.putFloat(((p >> 16 & 255) / 255f - .485f) / .229f);
        input.putFloat(((p >> 8 & 255) / 255f - .456f) / .224f);
        input.putFloat(((p & 255) / 255f - .406f) / .225f);
      }
    }
    input.rewind();
    output.rewind();
    try {
      net.run(input, output);
    } catch (RuntimeException e) {
      if (gpu == null) throw e;
      close();
      cpu();
      input.rewind();
      output.rewind();
      net.run(input, output);
    }
    output.rewind();
    output.asFloatBuffer().get(raw);
    float[] pred = new float[v.n];
    for (int y = 0; y < v.h; y++)
      for (int x = 0; x < v.w; x++) {
        double u = Math.max(0, Math.min(size - 1.0001, (x + .5) * size / v.w - .5)),
            vv = Math.max(0, Math.min(size - 1.0001, (y + .5) * size / v.h - .5));
        int ix = (int) u, iy = (int) vv, j = iy * size + ix;
        float a = raw[j], b = raw[j + 1], c = raw[j + size], d = raw[j + size + 1];
        double t = u - ix, s = vv - iy;
        pred[y * v.w + x] = (float) ((1 - s) * (a + (b - a) * t) + s * (c + (d - c) * t));
      }
    return pred;
  }

  public void close() {
    if (net != null) {
      net.close();
      net = null;
    }
    if (gpu != null) {
      gpu.close();
      gpu = null;
    }
  }
}
