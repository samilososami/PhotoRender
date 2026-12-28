package com.samilososami.photorender;

import java.io.ByteArrayOutputStream;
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
    return new String(bytes(file), StandardCharsets.UTF_8);
  }

  static byte[] bytes(File file) throws IOException {
    if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || file.length() > MAX_BYTES)
      throw new IOException("Result metadata is unavailable or too large.");
    // Recheck actual bytes as a file may grow after the length test. Small normal sidecars
    // do not allocate the full cap for every library row.
    int initial = (int) Math.min(MAX_BYTES, Math.max(32L, file.length()));
    try (FileInputStream input = new FileInputStream(file);
        ByteArrayOutputStream output = new ByteArrayOutputStream(initial)) {
      byte[] chunk = new byte[4096];
      int n;
      while ((n = input.read(chunk)) >= 0) {
        if (n == 0) throw new IOException("Result metadata could not be read.");
        if (n > MAX_BYTES - output.size()) throw new IOException("Result metadata is too large.");
        output.write(chunk, 0, n);
      }
      return output.toByteArray();
    }
  }

  private ResultMetadata() {}
}
