package com.hytaleinfinite.selftest;

import com.hytaleinfinite.signals.SignalNetwork;

/** Kept out of SelfTest, because the minimal server runs without the Signals classes. */
final class WiringAudit {
    private WiringAudit() {}

    static void check(SelfTest test) {
        var faults = SignalNetwork.auditFaults();
        long count = SignalNetwork.auditCount();
        // The other suites may never place a wire. These four always do.
        boolean ran = count > 0 || !System.getProperty("infinite.test", "").startsWith("signals") || "signalsCost".equals(System.getProperty("infinite.test"));
        test.expect(ran && faults.isEmpty(), "all " + count + " partial wiring solves match a complete one"
            + (faults.isEmpty() ? "" : " · " + faults));
    }
}
