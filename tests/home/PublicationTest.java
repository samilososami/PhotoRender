package com.samilososami.photorender;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * Plain JVM test of the exact on-device publication transaction, including mid-rename interruption.
 */
public class PublicationTest {
  static void put(File d, String f, String text) throws Exception {
    Files.writeString(new File(d, f).toPath(), text);
  }

  static void eq(File d, String f, String expected) throws Exception {
    String actual = Files.readString(new File(d, f).toPath());
    if (!expected.equals(actual)) throw new AssertionError(f + ": " + actual);
  }

  static void absent(File d, String name) {
    if (new File(d, name).exists()) throw new AssertionError(name + " should not exist");
  }

  static Path temp;

  public static void main(String[] args) throws Exception {
    temp = Files.createTempDirectory("photorender-publish-test");
    try {
      success();
      partialRollback();
      emptyRollback();
      noCheckpoint();
      System.out.println(
          "PASS 4/4: atomic publish, partial rollback, first-render rollback, reject missing"
              + " checkpoint.");
    } finally {
      try (var files = Files.walk(temp)) {
        for (Path p : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
      }
    }
  }

  static File[] scene(boolean prior) throws Exception {
    File d = Files.createTempDirectory(temp, "scan").toFile(), work = new File(d, ".render-work");
    Files.createDirectories(work.toPath());
    if (prior) {
      put(d, "model.ply", "old");
      put(d, "result.json", "old-result");
      put(d, "model.obj", "old-opt");
    }
    put(work, "model.ply", "new");
    put(work, "result.json", "new-result");
    put(work, "model.glb", "new-opt");
    put(d, "source.txt", "source protected");
    return new File[] {d, work};
  }

  static void success() throws Exception {
    File[] f = scene(true);
    RenderFiles.checkpoint(f[0], f[1]);
    RenderFiles.publish(f[0], f[1]);
    RenderFiles.restore(f[0], true);
    eq(f[0], "model.ply", "new");
    eq(f[0], "result.json", "new-result");
    absent(f[0], "model.obj");
    eq(f[0], "model.glb", "new-opt");
    eq(f[0], "source.txt", "source protected");
    absent(f[1], "publishing");
  }

  static void partialRollback() throws Exception {
    File[] f = scene(true);
    RenderFiles.checkpoint(f[0], f[1]);
    Files.move(
        new File(f[1], "model.ply").toPath(),
        new File(f[0], "model.ply").toPath(),
        StandardCopyOption.REPLACE_EXISTING);
    Files.delete(new File(f[0], "model.obj").toPath());
    Files.move(new File(f[1], "model.glb").toPath(), new File(f[0], "model.glb").toPath());
    RenderFiles.restore(f[0], false);
    RenderFiles.restore(f[0], false);
    eq(f[0], "model.ply", "old");
    eq(f[0], "result.json", "old-result");
    eq(f[0], "model.obj", "old-opt");
    absent(f[0], "model.glb");
    eq(f[0], "source.txt", "source protected");
  }

  static void emptyRollback() throws Exception {
    File[] f = scene(false);
    RenderFiles.checkpoint(f[0], f[1]);
    RenderFiles.publish(f[0], f[1]);
    RenderFiles.restore(f[0], false);
    for (String n : RenderFiles.OUTPUTS) absent(f[0], n);
    eq(f[0], "source.txt", "source protected");
  }

  static void noCheckpoint() throws Exception {
    File[] f = scene(true);
    try {
      RenderFiles.publish(f[0], f[1]);
      throw new AssertionError("Missing checkpoint accepted");
    } catch (IOException expected) {
    }
    eq(f[0], "model.ply", "old");
  }
}
