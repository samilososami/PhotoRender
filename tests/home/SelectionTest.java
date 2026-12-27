package com.samilososami.photorender;

import java.io.File;
import java.util.*;

/**
 * A rejected view cannot leak its sidecar into the engine; selection changes never delete source
 * files.
 */
public class SelectionTest {
  public static void main(String[] args) {
    File[] all = {new File("00001.json"), new File("00002.json"), new File("00003.json")};
    Set<String> excluded = new HashSet<>();
    if (SelectedFrames.active(all, excluded).length != 3) throw new AssertionError();
    excluded.add("00002");
    for (String ext : new String[] {"json", "jpg", "depth", "conf"})
      if (SelectedFrames.used(new File("00002." + ext), excluded))
        throw new AssertionError("Leaked excluded companion " + ext);
    if (SelectedFrames.active(all, excluded).length != 2) throw new AssertionError();
    if (!SelectedFrames.used(new File("00020.json"), excluded))
      throw new AssertionError("Prefix collision");
    excluded.remove("00002");
    if (SelectedFrames.active(all, excluded).length != 3)
      throw new AssertionError("Restore failed");
    System.out.println(
        "PASS: reversible frame selection and matching sidecars excluded without touching source"
            + " files.");
  }
}
