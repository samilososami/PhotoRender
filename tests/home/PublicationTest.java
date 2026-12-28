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
      detachedComplete();
      detachedInterrupted();
      protectedScratch();
      failedRestoreProtected();
      System.out.println(
          "PASS 8/8: atomic publish, partial rollback, first-render rollback, missing checkpoint,"
              + " committed/interrupted scratch detach, active/unresolved protection, failed"
              + " restore preservation.");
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

  static void verifyDetach(File[] f, String expected) throws Exception {
    File trash = RenderFiles.detachScratch(f[0], true);
    if (trash == null || !trash.isDirectory() || RenderFiles.detachedScratch(f[0]).size() != 1)
      throw new AssertionError("Scratch not detached or not discoverable");
    absent(f[0], ".render-work");
    eq(f[0], "model.ply", expected);
    eq(f[0], "source.txt", "source protected");
    // New render workspace is independent; a previous interrupted garbage removal is discoverable.
    Files.createDirectories(f[1].toPath());
    put(f[1], "new-worker", "active");
    if (RenderFiles.detachScratch(f[0], false) != null)
      throw new AssertionError("Active workspace detached");
    eq(f[1], "new-worker", "active");
    if (!RenderFiles.detachedScratch(f[0]).contains(trash))
      throw new AssertionError("Detached scratch not recoverable on next open");
  }

  static void detachedComplete() throws Exception {
    File[] f = scene(true);
    RenderFiles.checkpoint(f[0], f[1]);
    RenderFiles.publish(f[0], f[1]);
    RenderFiles.restore(f[0], true);
    verifyDetach(f, "new");
  }

  static void detachedInterrupted() throws Exception {
    File[] f = scene(true);
    RenderFiles.checkpoint(f[0], f[1]);
    RenderFiles.publish(f[0], f[1]);
    RenderFiles.restore(f[0], false);
    verifyDetach(f, "old");
  }

  static void protectedScratch() throws Exception {
    File[] f = scene(true);
    if (RenderFiles.detachScratch(f[0], false) != null)
      throw new AssertionError("Active scratch detached");
    RenderFiles.checkpoint(f[0], f[1]);
    if (RenderFiles.detachScratch(f[0], true) != null
        || !new File(f[1], "publishing").exists()
        || !new File(f[1], "previous/model.ply").exists())
      throw new AssertionError("Unresolved marker or backup lost");
  }

  static void failedRestoreProtected() throws Exception {
    File[] f = scene(true);
    put(f[1], "publishing", "");
    put(f[1], "previous", "broken backup");
    try {
      RenderFiles.restore(f[0], false);
      throw new AssertionError("Malformed backup accepted");
    } catch (IOException expected) {
    }
    if (RenderFiles.detachScratch(f[0], true) != null)
      throw new AssertionError("Failed restore discarded scratch");
    eq(f[1], "previous", "broken backup");
    eq(f[0], "model.ply", "old");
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
