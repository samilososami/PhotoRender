package com.samilososami.photorender;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** Test inspection eligibility independent of the required publication pair. */
public final class StoredModelTest {
  static void check(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
  public static void main(String[] args) throws Exception {
    Path root=Files.createTempDirectory("photorender-stored-model-");
    Path project=Files.createDirectory(root.resolve("project"));
    File d=project.toFile();
    Path ply=project.resolve("model.ply"), result=project.resolve("result.json");
    try {
      Files.writeString(ply,"stored geometry");
      check(StoredModel.inspectable(d,false) && !WorkspaceRescue.hasSavedModel(d),"missing sidecar permits inspection but not publication");
      check(StoredModel.completeLabel(false,true,false).equals("Stored model · unverified"),"metadata loss cannot show Model ready");
      Files.createFile(result);
      check(StoredModel.inspectable(d,false) && !WorkspaceRescue.hasSavedModel(d),"zero sidecar permits inspection but not publication");
      Files.writeString(result,"{broken");
      check(StoredModel.inspectable(d,false) && WorkspaceRescue.hasSavedModel(d),"raw pair requirement unchanged; parse validity separate");
      check(!StoredModel.recordedMetadata(10,4,null) && !StoredModel.recordedMetadata(null,null,true)
          && StoredModel.recordedMetadata(10,0,true),"recorded facts require counts and explicit scale flag");
      check(StoredModel.completeLabel(false,true,true).equals("Model ready"),"valid complete metadata retains label");
      check(!StoredModel.inspectable(d,true) && StoredModel.completeLabel(true,false,false).equals("Finalizing model"),"active publication hidden");
      Path scratch=Files.createDirectory(project.resolve(".render-work"));
      Files.createFile(scratch.resolve("publishing"));
      check(!StoredModel.inspectable(d,false),"unresolved publication marker blocks inspection");
      Files.delete(scratch.resolve("publishing"));
      check(StoredModel.inspectable(d,false),"resolved scratch alone does not hide stored model");
      Files.delete(scratch);
      Files.createSymbolicLink(project.resolve(".render-work"),root.resolve("missing"));
      check(!StoredModel.inspectable(d,false),"untrusted scratch path blocks inspection");
      Files.delete(project.resolve(".render-work"));
      check(Files.readString(ply).equals("stored geometry") && Files.readString(result).equals("{broken"),"inspection did not mutate output bytes");
      Files.delete(ply);Files.createSymbolicLink(ply,result);
      check(!StoredModel.inspectable(d,false),"symlink is not a real PLY");
      Files.delete(ply);Files.createFile(ply);
      check(!StoredModel.inspectable(d,false) && StoredModel.completeLabel(false,false,false).equals("Needs attention"),"empty PLY cannot be Model ready");
      Files.writeString(ply,"cache geometry");Files.writeString(project.resolve("project.json"),"cache metadata");
      Path frames=Files.createDirectory(project.resolve("frames"));
      check(StoredModel.disposableReferenceFiles(d),"only known empty reference structure is replaceable");
      Files.writeString(frames.resolve("00001.jpg"),"personal source");
      check(!StoredModel.disposableReferenceFiles(d),"reference location with source photos never erased");
      Files.delete(frames.resolve("00001.jpg"));
      Files.writeString(project.resolve("unrelated.txt"),"personal data");
      check(!StoredModel.disposableReferenceFiles(d),"unexpected user data blocks replacement");
      Files.delete(project.resolve("unrelated.txt"));
      Files.delete(result);Files.createSymbolicLink(result,ply);
      check(!StoredModel.disposableReferenceFiles(d),"symlinked cache entry blocks replacement");
      System.out.println("PASS: missing/empty/invalid sidecar inspection vs publication pair; active/unresolved/unsafe paths; complete labels; safe reference-cache allowlist.");
    } finally {
      try (var walk=Files.walk(root)) { for(Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path); }
    }
  }
}
