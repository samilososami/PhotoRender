package com.samilososami.photorender;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;

/** The route is the launch target, not a notification's later mutable project selection. */
public final class PhotoPickTargetTest {
  static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
  public static void main(String[] args) throws Exception {
    String original="/private/scans/A", later="/private/scans/B";
    ArrayList<String> checked=new ArrayList<>();
    PhotoPickTarget.Checked<String> resolver=path->{checked.add(path);return path;};
    // A saved/restore launch path remains A even after navigation changes to B.
    String pending=original; String scan=later;
    check(PhotoPickTarget.resolve(pending,true,resolver).equals(original) && scan.equals(later)
        && checked.equals(Arrays.asList(original)),"photo result must not route to later project");
    checked.clear();
    check(PhotoPickTarget.resolve(pending,false,resolver)==null && checked.isEmpty(),"cancel does not resolve or route");
    for(String invalid:new String[]{null,"","  "}){
      try {PhotoPickTarget.resolve(invalid,true,resolver);throw new AssertionError("missing path accepted");}
      catch(IOException expected) { }
    }
    check(checked.isEmpty(),"missing pending target never falls back to current project");
    try {PhotoPickTarget.resolve(original,true,path->{throw new IOException("deleted");});throw new AssertionError("deleted target accepted");}
    catch(IOException expected){check(expected.getMessage().equals("deleted"),"original checked failure propagated");}
    System.out.println("PASS: original picker launch route, restored path vs new navigation, cancellation, missing and deleted target fail closed.");
  }
}
