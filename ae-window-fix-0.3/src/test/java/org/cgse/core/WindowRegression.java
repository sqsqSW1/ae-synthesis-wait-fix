package org.cgse.core;

import dev.aewindow.ItemEvidence;

public final class WindowRegression {
    public static void run(String mode) throws Exception {
        boolean patched = "patched".equals(mode);
        if (ItemEvidence.class.isAssignableFrom(GraphJobRuntime.class) != patched)
            throw new AssertionError("Runtime mixin mismatch: " + mode);
        var type = Class.forName("org.cgse.core.JitGraphScheduler");
        boolean applied = java.util.Arrays.stream(type.getDeclaredFields())
            .anyMatch(f -> f.getName().contains("aewindow$scan"));
        if (applied != patched) throw new AssertionError("Scheduler mixin mismatch: " + mode);
        System.out.println("PASS injection " + mode);
        if ("unsupported".equals(mode)) return;
        new Scenarios(patched).run();
        new SafetyCases(patched).run();
        new Stress(patched).run();
    }
}
