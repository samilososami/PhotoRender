package com.samilososami.photorender;

/** Deterministic guard against stale dialog callbacks and replacement-dialog dismissals. */
public final class ProjectModalScopeTest {
  static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
  public static void main(String[] args){
    ProjectModalScope scope=new ProjectModalScope();
    String a="/scans/A", b="/scans/B";int project=2,frames=4;
    ProjectModalScope.Token rename=scope.begin(a,project);
    check(scope.allows(rename,a,project),"normal A rename allowed");
    check(!scope.allows(rename,b,project),"rename callback cannot act on B");
    check(!scope.allows(rename,a,frames),"page change rejects old project dialog");
    scope.clear();check(!scope.allows(rename,a,project),"A→B→A cannot resurrect stale dialog");
    ProjectModalScope.Token manage=scope.begin(a,project);
    ProjectModalScope.Token quality=scope.begin(a,project);
    scope.end(manage);
    check(!scope.allows(manage,a,project)&&scope.allows(quality,a,project),"replacement modality supersedes old callback; late old dismissal cannot invalidate new");
    scope.end(quality);check(!scope.allows(quality,a,project),"cancel/dismiss invalidates current action");
    ProjectModalScope.Token missing=scope.begin(null,project);check(!scope.allows(missing,null,project),"no project cannot authorize mutation");
    System.out.println("PASS: project dialog same-target/page, navigation invalidation including A→B→A, replacement and cancellation guard.");
  }
}
