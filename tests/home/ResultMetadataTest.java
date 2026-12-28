package com.samilososami.photorender;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;

public final class ResultMetadataTest {
  public static void main(String[] args) throws Exception {
    File dir = Files.createTempDirectory("photorender-result-").toFile();
    File meta = new File(dir, "result.json"), model = new File(dir, "model.ply");
    try {
      String valid = "{\"metric\":true,\"vertices\":10,\"faces\":3}";
      Files.writeString(meta.toPath(), valid);
      Files.writeString(model.toPath(), "saved-model-bytes");
      if (!ResultMetadata.read(meta).equals(valid)) throw new AssertionError("small result corrupted");
      // Sparse length: exercises rejection without allocating or writing a huge buffer.
      try (RandomAccessFile f = new RandomAccessFile(meta, "rw")) { f.setLength(1024L * 1024 * 1024); }
      try { ResultMetadata.read(meta); throw new AssertionError("oversized metadata accepted"); }
      catch (IOException expected) { }
      if (meta.length() != 1024L*1024*1024 || !Files.readString(model.toPath()).equals("saved-model-bytes"))
        throw new AssertionError("oversized sidecar rejection changed stored bytes");
      try (RandomAccessFile f = new RandomAccessFile(meta,"rw")) {f.setLength(ResultMetadata.MAX_BYTES);}
      if (ResultMetadata.read(meta).length() != ResultMetadata.MAX_BYTES) throw new AssertionError("boundary rejected");
      try (RandomAccessFile f = new RandomAccessFile(meta,"rw")) {f.setLength(ResultMetadata.MAX_BYTES+1L);}
      try { ResultMetadata.read(meta); throw new AssertionError("one byte over cap accepted"); }
      catch (IOException expected) { }
      System.out.println("PASS: bounded 256KiB result metadata read; 1GiB sparse and cap+1 rejected, stored model unchanged.");
    } finally { meta.delete(); model.delete(); dir.delete(); }
  }
}
