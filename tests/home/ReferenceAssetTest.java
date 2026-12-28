package com.samilososami.photorender;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Exact streamed cache integrity including same-length damage and bounded rejection. */
public final class ReferenceAssetTest {
  static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
  public static void main(String[] args) throws Exception {
    byte[] bundled=new byte[128*1024+7]; new java.util.Random(43).nextBytes(bundled);
    ReferenceAsset.Fingerprint expected=ReferenceAsset.stream(new ByteArrayInputStream(bundled),null,ReferenceAsset.MAX_BUNDLED_BYTES);
    check(expected.size==bundled.length,"fingerprint counts exact bytes");
    Path dir=Files.createTempDirectory("photorender-reference-"); Path file=dir.resolve("model.ply");
    try {
      Files.write(file,bundled); check(ReferenceAsset.matches(file.toFile(),expected),"exact cached mesh accepted");
      Files.write(file,Arrays.copyOf(bundled,128));check(!ReferenceAsset.matches(file.toFile(),expected),"truncated mesh rejected");
      byte[] corrupt=bundled.clone();corrupt[712]^=1;Files.write(file,corrupt);check(!ReferenceAsset.matches(file.toFile(),expected),"same-length changed geometry rejected");
      try(RandomAccessFile sparse=new RandomAccessFile(file.toFile(),"rw")){sparse.setLength(1024L*1024*1024);}
      check(!ReferenceAsset.matches(file.toFile(),expected),"giant sparse cache rejected before reading");
      check(Files.size(file)==1024L*1024*1024,"integrity check did not mutate cache");
      try { ReferenceAsset.stream(new ByteArrayInputStream(bundled),null,bundled.length-1);throw new AssertionError("over-limit actual read accepted"); }
      catch(IOException expectedFailure) { }
      ByteArrayOutputStream copy=new ByteArrayOutputStream();
      check(expected.same(ReferenceAsset.stream(new ByteArrayInputStream(bundled),copy,bundled.length))&&Arrays.equals(copy.toByteArray(),bundled),"verified staging copy exact");
      Files.delete(file); Path unrelated=Files.write(dir.resolve("unrelated"),bundled);Files.createSymbolicLink(file,unrelated);
      check(!ReferenceAsset.matches(file.toFile(),expected),"symbolic link refused even if bytes match");
      System.out.println("PASS: streamed bundled fingerprint, exact/truncated/same-length/giant cache controls, bounded growth and staged copy; no source mutation.");
    } finally {try(var walk=Files.walk(dir)){for(Path p:walk.sorted(java.util.Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
  }
}
