package com.samilososami.photorender;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Selected-workspace rescue is a copy transaction. The original is never changed by recovery. */
final class WorkspaceRescue {
  interface MetadataWriter {
    void write(File staging, CopySummary summary) throws Exception;
  }

  static final class CopySummary {
    final boolean modelRetained, resultRetained, publicationUnresolved;

    CopySummary(boolean modelRetained, boolean resultRetained, boolean publicationUnresolved) {
      this.modelRetained = modelRetained;
      this.resultRetained = resultRetained;
      this.publicationUnresolved = publicationUnresolved;
    }
  }

  static File child(File library, String path) throws IOException {
    if (path == null) throw new IOException("No workspace selected.");
    File requested = new File(path),
        base = library.getCanonicalFile(),
        d = requested.getCanonicalFile();
    if (Files.isSymbolicLink(requested.toPath())
        || !base.equals(d.getParentFile())
        || !d.isDirectory()
        || d.getName().startsWith(".")) throw new IOException("Not a local scan workspace.");
    return d;
  }

  static boolean recognizable(File d) {
    return regular(new File(d, "project.json"))
        || regular(new File(d, "project.json.bak"))
        || regular(new File(d, "project.json.new"))
        || Files.isDirectory(new File(d, "frames").toPath(), LinkOption.NOFOLLOW_LINKS)
        || regular(new File(d, "model.ply"))
        || regular(new File(d, "result.json"));
  }

  static boolean regular(File f) {
    return Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS);
  }

  static boolean present(File f) {
    return Files.exists(f.toPath(), LinkOption.NOFOLLOW_LINKS);
  }

  static boolean marker(File d) {
    File work = new File(d, ".render-work");
    return present(work)
        && (!Files.isDirectory(work.toPath(), LinkOption.NOFOLLOW_LINKS)
            || present(new File(work, "publishing")));
  }

  private static void copyFile(File from, File to) throws IOException {
    if (!present(from)) return;
    if (!regular(from))
      throw new IOException("A saved workspace entry is not a regular file. Original preserved.");
    Files.copy(from.toPath(), to.toPath());
  }

  private static void copyTree(File from, File to) throws IOException {
    if (!present(from)) {
      Files.createDirectories(to.toPath());
      return;
    }
    if (!Files.isDirectory(from.toPath(), LinkOption.NOFOLLOW_LINKS))
      throw new IOException("Invalid saved folder. Original preserved.");
    Path origin = from.toPath(), dest = to.toPath();
    Files.walkFileTree(
        origin,
        new SimpleFileVisitor<Path>() {
          @Override
          public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a)
              throws IOException {
            Files.createDirectories(dest.resolve(origin.relativize(dir)));
            return FileVisitResult.CONTINUE;
          }

          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
            if (!a.isRegularFile() || a.isSymbolicLink())
              throw new IOException("Unsupported workspace entry. Original preserved.");
            Files.copy(file, dest.resolve(origin.relativize(file)));
            return FileVisitResult.CONTINUE;
          }
        });
  }

  static boolean hasSavedPly(File d) {
    File ply = new File(d, "model.ply");
    return regular(ply) && ply.length() > 0;
  }

  static boolean hasSavedModel(File d) {
    File ply = new File(d, "model.ply"), result = new File(d, "result.json");
    return regular(ply) && ply.length() > 0 && regular(result) && result.length() > 0;
  }

  private static long sizeTree(File f) throws IOException {
    if (!present(f)) return 0;
    if (regular(f)) return f.length();
    if (!Files.isDirectory(f.toPath(), LinkOption.NOFOLLOW_LINKS))
      throw new IOException("Unsupported workspace entry. Original preserved.");
    final long[] bytes = {0};
    Files.walkFileTree(
        f.toPath(),
        new SimpleFileVisitor<Path>() {
          @Override
          public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
            if (!a.isRegularFile() || a.isSymbolicLink())
              throw new IOException("Unsupported workspace entry. Original preserved.");
            try {
              bytes[0] = Math.addExact(bytes[0], a.size());
            } catch (ArithmeticException e) {
              throw new IOException("Workspace too large to copy.");
            }
            return FileVisitResult.CONTINUE;
          }
        });
    return bytes[0];
  }

  private static void ensureSpace(File base, File source) throws IOException {
    long required = sizeTree(new File(source, "frames"));
    try {
      for (String n : new String[] {"project.json", "project.json.bak", "project.json.new"})
        required = Math.addExact(required, sizeTree(new File(source, n)));
      for (String n : RenderFiles.OUTPUTS)
        required = Math.addExact(required, sizeTree(new File(source, n)));
      if (marker(source)) {
        File work = new File(source, ".render-work");
        if (!Files.isDirectory(work.toPath(), LinkOption.NOFOLLOW_LINKS))
          throw new IOException("Unresolved workspace folder is unsafe. Original preserved.");
        required = Math.addExact(required, sizeTree(new File(work, "previous")));
        required = Math.addExact(required, sizeTree(new File(work, "publishing")));
      }
      required = Math.addExact(required, 2L * 1024 * 1024);
    } catch (ArithmeticException e) {
      throw new IOException("Workspace too large to copy.");
    }
    if (base.getUsableSpace() < required)
      throw new IOException(
          "Not enough local storage for an independent recovered copy. Original preserved.");
  }

  /** Caller proves no active rescue under the same admission lock. Detach first, erase later. */
  static List<File> detachAbandoned(File library, boolean inactive) throws IOException {
    List<File> trash = new ArrayList<>();
    if (!inactive) return trash;
    File[] children = library.listFiles();
    if (children == null) return trash;
    for (File f : children) {
      String n = f.getName();
      if (!Files.isDirectory(f.toPath(), LinkOption.NOFOLLOW_LINKS)) continue;
      if (n.matches("\\.rescue-[0-9]+")) {
        File detached = new File(library, ".rescue-trash-" + UUID.randomUUID());
        Files.move(f.toPath(), detached.toPath(), StandardCopyOption.ATOMIC_MOVE);
        trash.add(detached);
      } else if (n.matches(
          "\\.rescue-trash-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))
        trash.add(f);
    }
    return trash;
  }

  static void copyStoredPly(File library, String path, BooleanSupplier allowed, OutputStream output)
      throws IOException {
    File d = child(library, path), ply = new File(d, "model.ply");
    if (!allowed.getAsBoolean() || !hasSavedPly(d))
      throw new IOException("Stored PLY unavailable or workspace active.");
    long length = ply.length(), stamp = ply.lastModified(), copied = 0;
    try (InputStream in = new FileInputStream(ply)) {
      byte[] buf = new byte[65536];
      int n;
      while ((n = in.read(buf)) != -1) {
        output.write(buf, 0, n);
        copied += n;
      }
    }
    if (copied != length
        || ply.length() != length
        || ply.lastModified() != stamp
        || !allowed.getAsBoolean()) throw new IOException("Stored model changed while copying.");
    output.flush();
  }

  static File recoverCopy(
      File library, String path, BooleanSupplier allowed, MetadataWriter metadata)
      throws Exception {
    File source = child(library, path);
    if (!recognizable(source) || !allowed.getAsBoolean())
      throw new IOException("Workspace is active or no longer available.");
    ensureSpace(library, source);
    File staging = Files.createTempDirectory(library.toPath(), ".rescue-").toFile();
    boolean published = false;
    try {
      copyTree(new File(source, "frames"), new File(staging, "frames"));
      File backup = new File(staging, "rescue-original");
      Files.createDirectories(backup.toPath());
      for (String n : new String[] {"project.json", "project.json.bak", "project.json.new"})
        copyFile(new File(source, n), new File(backup, n));
      boolean unresolved = marker(source), model = hasSavedPly(source) && !unresolved;
      boolean result =
          regular(new File(source, "result.json")) && new File(source, "result.json").length() > 0;
      if (model) {
        for (String n : RenderFiles.OUTPUTS) copyFile(new File(source, n), new File(staging, n));
      } else {
        File unverified = new File(backup, "unverified-output");
        Files.createDirectories(unverified.toPath());
        for (String n : RenderFiles.OUTPUTS) copyFile(new File(source, n), new File(unverified, n));
        if (unresolved) {
          if (!Files.isDirectory(
              new File(source, ".render-work").toPath(), LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Unresolved workspace folder is unsafe. Original preserved.");
          copyFile(new File(source, ".render-work/publishing"), new File(backup, "publishing"));
          File previous = new File(source, ".render-work/previous");
          if (Files.isDirectory(previous.toPath(), LinkOption.NOFOLLOW_LINKS))
            copyTree(previous, new File(backup, "previous-model"));
        }
      }
      metadata.write(staging, new CopySummary(model, result, unresolved));
      if (!regular(new File(staging, "project.json"))
          || !allowed.getAsBoolean()
          || !source.isDirectory())
        throw new IOException("Recovery stopped before committing. Original preserved.");
      File target = new File(library, UUID.randomUUID().toString());
      Files.move(staging.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
      published = true;
      return target;
    } finally {
      if (!published && present(staging))
        try {
          erase(staging);
        } catch (IOException ignored) {
        }
    }
  }

  static void deleteSelected(File library, String path, BooleanSupplier allowed)
      throws IOException {
    File d = child(library, path);
    if (!recognizable(d) || !allowed.getAsBoolean())
      throw new IOException("Workspace is active or no longer available.");
    erase(d);
  }

  static void erase(File d) throws IOException {
    if (Files.isDirectory(d.toPath(), LinkOption.NOFOLLOW_LINKS)) {
      File[] children = d.listFiles();
      if (children == null) throw new IOException("Cannot read workspace folder.");
      for (File f : children) erase(f);
    }
    Files.deleteIfExists(d.toPath());
  }

  private WorkspaceRescue() {}
}
