package com.samilososami.photorender;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

/** Snapshot of committed frame record IDs; individual raw frame files are append-only. */
final class FrameRevision {
  static String of(File[] frames) {
    String[] ids = Arrays.stream(frames).map(File::getName).sorted().toArray(String[]::new);
    try {
      MessageDigest digest = MessageDigest.getInstance("SHA-256");
      for (String id : ids) {
        digest.update(id.getBytes(StandardCharsets.UTF_8));
        digest.update((byte) 0);
      }
      StringBuilder out = new StringBuilder();
      for (byte b : digest.digest())
        out.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
      return out.toString();
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new AssertionError(e);
    }
  }

  static boolean changed(int count, String revision, File[] frames) {
    return count != frames.length
        || (revision != null && !revision.isEmpty() && !revision.equals(of(frames)));
  }

  private FrameRevision() {}
}
