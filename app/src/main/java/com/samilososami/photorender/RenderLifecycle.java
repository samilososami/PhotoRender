package com.samilososami.photorender;

/**
 * One render generation. Its finalisation boundary is irrevocable, so a late cancel cannot undo a
 * durable success.
 */
final class RenderLifecycle {
  enum Phase {
    ACTIVE,
    CANCELLED,
    FINALIZING,
    FINISHED
  }

  private volatile Phase phase = Phase.ACTIVE;
  final String token;

  RenderLifecycle(String token) {
    this.token = token;
  }

  synchronized boolean cancel(String token) {
    if (!this.token.equals(token) || phase != Phase.ACTIVE) return false;
    phase = Phase.CANCELLED;
    return true;
  }

  synchronized boolean beginCommit() {
    if (phase != Phase.ACTIVE) return false;
    phase = Phase.FINALIZING;
    return true;
  }

  synchronized void finish() {
    phase = Phase.FINISHED;
  }

  boolean cancelled() {
    return phase == Phase.CANCELLED;
  }

  boolean active() {
    return phase == Phase.ACTIVE;
  }

  boolean finalizing() {
    return phase == Phase.FINALIZING;
  }

  boolean finished() {
    return phase == Phase.FINISHED;
  }
}
