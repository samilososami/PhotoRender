package com.samilososami.photorender;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Streaming fingerprint of the installed bundled reference; cached bytes must match exactly. */
final class ReferenceAsset {
  static final long MAX_BUNDLED_BYTES = 32L * 1024 * 1024;
  static final class Fingerprint {
    final long size;
    private final byte[] digest;

    private Fingerprint(long size, byte[] digest) {
      this.size = size;
      this.digest = digest;
    }

    boolean same(Fingerprint other) {
      return other != null && size == other.size && MessageDigest.isEqual(digest, other.digest);
    }
  }

  /** Takes ownership of input; caller owns optional output. Never reads beyond limit + one byte. */
  static Fingerprint stream(InputStream input, OutputStream copy, long limit) throws IOException {
    if (limit < 1 || limit > MAX_BUNDLED_BYTES) throw new IOException("Invalid reference size limit.");
    final MessageDigest digest;
    try {
      digest = MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
    long size = 0;
    byte[] buffer = new byte[65536];
    try (InputStream source = input) {
      while (true) {
        int requested = (int) Math.min(buffer.length, limit - size + 1);
        int n = source.read(buffer, 0, requested);
        if (n < 0) break;
        if (n == 0) throw new IOException("Reference geometry could not be read.");
        if (n > limit - size) throw new IOException("Reference geometry exceeds the size limit.");
        digest.update(buffer, 0, n);
        if (copy != null) copy.write(buffer, 0, n);
        size += n;
      }
    }
    if (size == 0) throw new IOException("Missing reference geometry.");
    return new Fingerprint(size, digest.digest());
  }

  static boolean matches(File file, Fingerprint expected) throws IOException {
    // Reject a giant or truncated cache by length before opening it. The bounded stream also
    // rejects growth after this check; a same-length corruption changes the fingerprint.
    if (!Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS) || file.length() != expected.size)
      return false;
    return expected.same(stream(new FileInputStream(file), null, expected.size));
  }

  private ReferenceAsset() {}
}
