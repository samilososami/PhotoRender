package com.samilososami.photorender;

import java.io.File;
import java.util.ArrayList;
import java.util.Set;

/** A scan keeps its original frame files. Only the current reconstruction snapshot is filtered. */
final class SelectedFrames {
  static String stem(String name) {
    int n = name.indexOf('.');
    return n <= 0 ? name : name.substring(0, n);
  }

  static boolean used(File file, Set<String> excluded) {
    return !excluded.contains(stem(file.getName()));
  }

  static File[] active(File[] frames, Set<String> excluded) {
    if (excluded.isEmpty()) return frames;
    ArrayList<File> out = new ArrayList<>();
    for (File f : frames) if (used(f, excluded)) out.add(f);
    return out.toArray(new File[0]);
  }

  private SelectedFrames() {}
}
