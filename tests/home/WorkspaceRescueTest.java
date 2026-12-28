package com.samilososami.photorender;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

/** Tests production copy/delete/export transaction with a real JPEG and parseable PLY fixture. */
public final class WorkspaceRescueTest {
  static final byte[] corrupt =
      "{ intentionally truncated metadata".getBytes(StandardCharsets.UTF_8);
  static final String ply =
      "ply\n"
          + "format ascii 1.0\n"
          + "element vertex 3\n"
          + "property float x\n"
          + "property float y\n"
          + "property float z\n"
          + "property uchar red\n"
          + "property uchar green\n"
          + "property uchar blue\n"
          + "element face 1\n"
          + "property list uchar int vertex_indices\n"
          + "end_header\n"
          + "0 0 0 255 0 0\n"
          + "1 0 0 0 255 0\n"
          + "0 1 0 0 0 255\n"
          + "3 0 1 2\n";
  static final String result =
      "{\"vertices\":3,\"faces\":1,\"sourceFrames\":27,\"selectedFrames\":20}";
  static File root, damaged, sibling;

  static void check(boolean yes, String why) {
    if (!yes) throw new AssertionError(why);
  }

  static void put(File d, String n, byte[] data) throws Exception {
    File f = new File(d, n);
    Files.createDirectories(f.getParentFile().toPath());
    Files.write(f.toPath(), data);
  }

  static void put(File d, String n, String data) throws Exception {
    put(d, n, data.getBytes(StandardCharsets.UTF_8));
  }

  static byte[] read(File d, String n) throws Exception {
    return Files.readAllBytes(new File(d, n).toPath());
  }

  static void same(File a, String an, File b, String bn) throws Exception {
    check(Arrays.equals(read(a, an), read(b, bn)), "bytes differ: " + an + " vs " + bn);
  }

  static File damaged(String id, boolean output) throws Exception {
    File d = new File(root, id);
    Files.createDirectories(new File(d, "frames").toPath());
    put(d, "project.json", corrupt);
    BufferedImage img = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
    img.setRGB(0, 0, 0xff00ff);
    check(ImageIO.write(img, "JPEG", new File(d, "frames/00000.jpg")), "JPEG fixture creation");
    put(d, "frames/00000.json", "{\"width\":32,\"height\":32}");
    if (output) {
      put(d, "model.ply", ply);
      put(d, "result.json", result);
    }
    return d;
  }

  static int visible() {
    File[] f = root.listFiles((d, n) -> !n.startsWith("."));
    return f == null ? 0 : f.length;
  }

  static WorkspaceRescue.MetadataWriter writer() {
    return (stage, summary) ->
        put(
            stage,
            "project.json",
            "{\"name\":\"Rescued\",\"mode\":\"object\",\"status\":\"draft\"}");
  }

  static void expectFailure(Action a) throws Exception {
    try {
      a.run();
      throw new AssertionError("Expected failure");
    } catch (IOException expected) {
    }
  }

  interface Action {
    void run() throws Exception;
  }

  public static void main(String[] args) throws Exception {
    root = Files.createTempDirectory("workspace-rescue-suite").toFile();
    try {
      damaged = damaged("damaged-one", true);
      sibling = damaged("healthy-sibling", true);
      put(sibling, "project.json", "{\"name\":\"Healthy\",\"mode\":\"room\",\"status\":\"draft\"}");
      byte[] siblingRecord = read(sibling, "project.json");
      int initial = visible();
      File recovered =
          WorkspaceRescue.recoverCopy(
              root,
              damaged.getPath(),
              () -> true,
              (stage, summary) -> {
                check(
                    summary.modelRetained
                        && summary.resultRetained
                        && !summary.publicationUnresolved,
                    "actual saved model retained");
                writer().write(stage, summary);
              });
      check(
          visible() == initial + 1 && !recovered.equals(damaged),
          "new copy published independently");
      same(recovered, "rescue-original/project.json", damaged, "project.json");
      same(recovered, "frames/00000.jpg", damaged, "frames/00000.jpg");
      same(recovered, "frames/00000.json", damaged, "frames/00000.json");
      same(recovered, "model.ply", damaged, "model.ply");
      same(recovered, "result.json", damaged, "result.json");
      check(Arrays.equals(corrupt, read(damaged, "project.json")), "original metadata overwritten");
      check(
          ImageIO.read(new File(recovered, "frames/00000.jpg")) != null,
          "recovered JPEG not decodable");
      put(recovered, "frames/00000.json", "changed in copy");
      check(
          !Arrays.equals(read(recovered, "frames/00000.json"), read(damaged, "frames/00000.json")),
          "aliasing original and copy");
      check(Arrays.equals(siblingRecord, read(sibling, "project.json")), "healthy sibling changed");
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      WorkspaceRescue.copyStoredPly(root, damaged.getPath(), () -> true, out);
      check(
          Arrays.equals(out.toByteArray(), read(damaged, "model.ply")),
          "direct export bytes differ");
      expectFailure(
          () ->
              WorkspaceRescue.copyStoredPly(
                  root, damaged.getPath(), () -> false, new ByteArrayOutputStream()));
      int beforeFailure = visible();
      expectFailure(
          () -> WorkspaceRescue.recoverCopy(root, damaged.getPath(), () -> false, writer()));
      expectFailure(() -> WorkspaceRescue.deleteSelected(root, damaged.getPath(), () -> false));
      check(visible() == beforeFailure && damaged.exists(), "active guard changed filesystem");
      expectFailure(
          () ->
              WorkspaceRescue.recoverCopy(
                  root,
                  damaged.getPath(),
                  () -> true,
                  (stage, summary) -> {
                    throw new IOException("No space left on device");
                  }));
      check(
          visible() == beforeFailure && Arrays.equals(corrupt, read(damaged, "project.json")),
          "ENOSPC simulated writer failure lost original or published copy");
      check(
          Arrays.stream(root.list()).noneMatch(n -> n.startsWith(".rescue-")),
          "failed staging leaked");
      AtomicInteger checks = new AtomicInteger();
      expectFailure(
          () ->
              WorkspaceRescue.recoverCopy(
                  root, damaged.getPath(), () -> checks.incrementAndGet() == 1, writer()));
      check(visible() == beforeFailure, "became active before commit, copy still published");
      File outside = Files.createTempDirectory("rescue-outside").toFile();
      try {
        Files.createSymbolicLink(new File(root, "symlink").toPath(), sibling.toPath());
        expectFailure(
            () ->
                WorkspaceRescue.recoverCopy(
                    root, new File(root, "symlink").getPath(), () -> true, writer()));
        expectFailure(() -> WorkspaceRescue.deleteSelected(root, outside.getPath(), () -> true));
        Files.delete(new File(root, "symlink").toPath());
      } finally {
        WorkspaceRescue.erase(outside);
      }
      File uncertain = damaged("uncertain", true);
      put(uncertain, ".render-work/publishing", "");
      put(uncertain, ".render-work/previous/model.ply", ply);
      put(uncertain, ".render-work/previous/result.json", result);
      File uncertainCopy =
          WorkspaceRescue.recoverCopy(
              root,
              uncertain.getPath(),
              () -> true,
              (stage, summary) -> {
                check(
                    !summary.modelRetained && summary.publicationUnresolved, "uncertain promoted");
                writer().write(stage, summary);
              });
      check(!new File(uncertainCopy, "model.ply").exists(), "uncertain model incorrectly promoted");
      same(uncertainCopy, "rescue-original/unverified-output/model.ply", uncertain, "model.ply");
      same(
          uncertainCopy,
          "rescue-original/previous-model/model.ply",
          uncertain,
          ".render-work/previous/model.ply");
      check(new File(uncertain, ".render-work/publishing").exists(), "original marker lost");
      File noResult = damaged("ply-only", true);
      Files.delete(new File(noResult, "result.json").toPath());
      File plyCopy =
          WorkspaceRescue.recoverCopy(
              root,
              noResult.getPath(),
              () -> true,
              (stage, summary) -> {
                check(
                    summary.modelRetained && !summary.resultRetained,
                    "PLY-only recovery discarded intact model");
                writer().write(stage, summary);
              });
      same(plyCopy, "model.ply", noResult, "model.ply");
      File stale = new File(root, ".rescue-12345");
      Files.createDirectories(stale.toPath());
      put(stale, "file", "abandoned");
      check(
          WorkspaceRescue.detachAbandoned(root, false).isEmpty() && stale.exists(),
          "active staging discarded");
      List<File> detached = WorkspaceRescue.detachAbandoned(root, true);
      check(
          detached.size() == 1 && !stale.exists() && detached.get(0).exists(),
          "stale stage not detached");
      check(
          WorkspaceRescue.detachAbandoned(root, true).contains(detached.get(0)),
          "abandoned deletion not retried");
      WorkspaceRescue.erase(detached.get(0));
      WorkspaceRescue.deleteSelected(root, damaged.getPath(), () -> true);
      check(
          !damaged.exists()
              && recovered.exists()
              && sibling.exists()
              && Arrays.equals(siblingRecord, read(sibling, "project.json")),
          "selected delete touched healthy or recovered copy");
      System.out.println(
          "PASS: damaged metadata/JPEG/model rescue, independent exact copy and raw PLY export,"
              + " active/late guards, ENOSPC rollback, canonical path/symlink guard, unresolved"
              + " output backup, PLY-only recovery, abandoned staging reclamation, selected delete"
              + " and healthy sibling isolation.");
    } finally {
      WorkspaceRescue.erase(root);
    }
  }
}
