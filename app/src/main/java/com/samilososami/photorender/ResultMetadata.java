package com.samilososami.photorender;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** Result metadata is optional and untrusted; never allocate proportional to the sidecar size. */
final class ResultMetadata {
  static final int MAX_BYTES = 256 * 1024;

  static String read(File file) throws IOException {
    if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || file.length() > MAX_BYTES)
      throw new IOException("Result metadata is unavailable or too large.");
    // Recheck actual bytes as a file may grow after the length test.
    byte[] bytes = new byte[MAX_BYTES + 1];
    int used = 0;
    try (FileInputStream input = new FileInputStream(file)) {
      while (used < bytes.length) {
        int n = input.read(bytes, used, bytes.length - used);
        if (n < 0) break;
        if (n == 0) throw new IOException("Result metadata could not be read.");
        used += n;
      }
    }
    if (used > MAX_BYTES) throw new IOException("Result metadata is too large.");
    return new String(bytes, 0, used, StandardCharsets.UTF_8);
  }

  private ResultMetadata() {}
}
