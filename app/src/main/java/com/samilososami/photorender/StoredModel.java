package com.samilososami.photorender;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;

/** A stored PLY may be inspectable without its optional result metadata; it is not a new commit. */
final class StoredModel {
  static boolean inspectable(File dir, boolean activePublication) {
    return !activePublication
        && Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS)
        && !WorkspaceRescue.marker(dir)
        && WorkspaceRescue.hasSavedPly(dir);
  }

  static boolean recordedCounts(Object vertices, Object faces) {
    Integer v = ModelFacts.count(vertices), f = ModelFacts.count(faces);
    return v != null && v > 0 && f != null;
  }

  static boolean recordedMetadata(Object vertices, Object faces, Object metric) {
    return recordedCounts(vertices, faces) && ModelFacts.metric(metric) != null;
  }

  static String completeLabel(boolean active, boolean inspectable, boolean metadataRecorded) {
    if (active) return "Finalizing model";
    if (!inspectable) return "Needs attention";
    return metadataRecorded ? "Model ready" : "Stored model · unverified";
  }

  /** Only the reserved, disposable reference cache's known files may be replaced. */
  static boolean disposableReferenceFiles(File dir) {
    if (!Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS) || WorkspaceRescue.marker(dir))
      return false;
    File[] entries = dir.listFiles();
    if (entries == null) return false;
    for (File entry : entries) {
      if ("frames".equals(entry.getName())) {
        if (!Files.isDirectory(entry.toPath(), LinkOption.NOFOLLOW_LINKS)) return false;
        String[] contents = entry.list();
        if (contents == null || contents.length != 0) return false;
      } else if (!("project.json".equals(entry.getName()) || "model.ply".equals(entry.getName())
          || "result.json".equals(entry.getName())) || !WorkspaceRescue.regular(entry)) return false;
    }
    return true;
  }

  private StoredModel() {}
}
