package com.samilososami.photorender;

import android.app.ActivityManager;
import android.content.Context;
import android.os.PowerManager;
import android.os.SystemClock;
import java.io.IOException;

/**
 * Watch coarse OS signals instead of probing device-specific GPU clocks or reading battery sensors.
 * Limits apply only to this render. The OS and hardware retain control of thermal protection.
 */
final class ReconResources {
  static final long MiB = 1024L * 1024;
  final ActivityManager am;
  final PowerManager pm;
  long next = 0, available = Long.MAX_VALUE, threshold = 0;
  boolean low, powerSave, lowRam;
  int thermal;

  ReconResources(Context c) {
    am = c.getSystemService(ActivityManager.class);
    pm = c.getSystemService(PowerManager.class);
    lowRam = am != null && am.isLowRamDevice();
    refresh();
  }

  void refresh() {
    long now = SystemClock.elapsedRealtime();
    if (now < next) return;
    next = now + 800;
    if (am != null) {
      ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
      am.getMemoryInfo(m);
      available = m.availMem;
      threshold = m.threshold;
      low = m.lowMemory;
    }
    if (pm != null) {
      thermal = pm.getCurrentThermalStatus();
      powerSave = pm.isPowerSaveMode();
    }
  }

  static long heapRemaining() {
    Runtime r = Runtime.getRuntime();
    return r.maxMemory() - r.totalMemory() + r.freeMemory();
  }

  boolean small() {
    return lowRam || Runtime.getRuntime().maxMemory() < 180 * MiB;
  }

  void checkSafe() throws IOException {
    refresh();
    if (thermal >= PowerManager.THERMAL_STATUS_CRITICAL)
      throw new IOException(
          "Device temperature is critical. The original photos are safe. Let the phone cool and run"
              + " reconstruction again.");
  }

  boolean reduced() {
    refresh();
    return thermal >= PowerManager.THERMAL_STATUS_MODERATE || powerSave || small();
  }

  String neuralBlock(boolean da) {
    refresh();
    if (thermal >= PowerManager.THERMAL_STATUS_SEVERE) return "The phone reported severe heat.";
    if (low
        || available < (da ? 520 : 215) * MiB + threshold
        || heapRemaining() < (da ? 36 : 20) * MiB) return "The phone reported limited memory.";
    return null;
  }

  int threads() {
    return Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), reduced() ? 2 : 4));
  }

  int limit(boolean detail, int qaOverride) {
    // QA can remove the ordinary sampling cap, but not thermal/memory safeguards.
    int normal = qaOverride > 0 ? Math.min(96, qaOverride) : (detail ? 36 : 20);
    return reduced() ? Math.min(normal, detail ? 14 : 10) : normal;
  }
}
