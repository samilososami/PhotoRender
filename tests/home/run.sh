#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/../.."
classes=$(mktemp -d)
trap 'rm -rf -- "$classes"' EXIT
javac --release 17 -d "$classes" app/src/main/java/com/samilososami/photorender/{RenderFiles,SelectedFrames,RenderLifecycle,FrameSources,ReconSelection,FocalEstimate,JobAdmission,WorkspaceRescue,FrameRevision,FrameNavigation,ModelFacts,ImportRevision,ResultMetadata,StoredModel,ReferenceAsset,PhotoPickTarget,ProjectModalScope}.java tests/home/{PublicationTest,SelectionTest,SourceAndLifecycleTest,WorkspaceRescueTest,ModelAndFrameUiTest,ImportRevisionTest,ResultMetadataTest,StoredModelTest,ReferenceAssetTest,PhotoPickTargetTest,ProjectModalScopeTest}.java
java -cp "$classes" com.samilososami.photorender.PublicationTest
java -cp "$classes" com.samilososami.photorender.SelectionTest
java -cp "$classes" com.samilososami.photorender.SourceAndLifecycleTest
java -cp "$classes" com.samilososami.photorender.WorkspaceRescueTest
java -cp "$classes" com.samilososami.photorender.ModelAndFrameUiTest

java -cp "$classes" com.samilososami.photorender.ImportRevisionTest
java -cp "$classes" com.samilososami.photorender.ResultMetadataTest
java -cp "$classes" com.samilososami.photorender.StoredModelTest
java -cp "$classes" com.samilososami.photorender.ReferenceAssetTest
java -cp "$classes" com.samilososami.photorender.PhotoPickTargetTest
java -cp "$classes" com.samilososami.photorender.ProjectModalScopeTest
