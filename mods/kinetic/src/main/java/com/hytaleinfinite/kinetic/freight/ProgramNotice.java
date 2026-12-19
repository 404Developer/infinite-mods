package com.hytaleinfinite.kinetic.freight;

import com.hytaleinfinite.kinetic.KineticText;

/** Keep a result independent of the language and lifetime of any open ledger.
 * Machine reading names and messages from the shipment provider pass through unchanged. */
record ProgramNotice(String key, String value, int row, String prefix) {
    static ProgramNotice note(String key) { return new ProgramNotice(key, "", 0, ""); }
    static ProgramNotice note(String key, int value) { return new ProgramNotice(key, Integer.toString(value), 0, ""); }
    static ProgramNotice raw(String value) { return new ProgramNotice("", value, 0, ""); }

    ProgramNotice at(int line) {
        return row != 0 ? this : new ProgramNotice(key, value, line, prefix);
    }

    ProgramNotice after(String label) {
        return new ProgramNotice(key, value, row, label);
    }

    String show(KineticText labels) {
        String text = key.isEmpty() ? value : labels.ui("program." + key, value);
        if (row > 0) text = labels.ui("program.line", row) + " · " + text;
        return prefix.isEmpty() ? text : labels.ui("program." + prefix) + " · " + text;
    }

    static ProgramNotice reason(IllegalArgumentException failure) {
        return failure instanceof Problem p ? p.detail : note("unknown");
    }

    static final class Problem extends IllegalArgumentException {
        private final ProgramNotice detail;

        Problem(String key) { this(note(key)); }
        Problem(String key, String argument) { this(new ProgramNotice(key, argument, 0, "")); }
        Problem(ProgramNotice detail) {
            super(detail.show(KineticText.DEFAULT));
            this.detail = detail;
        }
    }
}
