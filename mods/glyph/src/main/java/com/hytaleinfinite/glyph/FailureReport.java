package com.hytaleinfinite.glyph;

import java.io.PrintWriter;
import java.io.Writer;

/** Keep the JVM's normal cause, suppressed exception and shared-frame layout.
 * Exception messages from other plugins may contain very long text or line breaks. */
final class FailureReport extends PrintWriter {
    private static final int MESSAGE_LIMIT=210;
    private static final int TOTAL_LIMIT=16384;
    private final StringBuilder text=new StringBuilder();

    private FailureReport() { super(Writer.nullWriter()); }

    static void log(System.Logger logger,System.Logger.Level level,String context,Throwable error) {
        logger.log(level,()->context+System.lineSeparator()+describe(error));
    }

    static String describe(Throwable error) {
        var report=new FailureReport();
        try {
            error.printStackTrace(report);
        } catch (RuntimeException | StackOverflowError broken) {
            // A provider's Throwable may itself fail to render.
            report.println(error.getClass().getName()+" (trace unavailable)");
        }
        return report.text.toString();
    }

    @Override public void println(Object value) { println(String.valueOf(value)); }

    @Override public void println(String line) {
        if (text.length()>=TOTAL_LIMIT) return;
        if (line==null) line="null";
        int first=text.length();
        int i=0;
        while (i<line.length() && line.charAt(i)=='\t' && i<MESSAGE_LIMIT) {
            text.append('\t');
            i++;
        }
        while (i<line.length()) {
            if (text.length()-first>=MESSAGE_LIMIT) {
                text.append(" ... (message truncated)");
                break;
            }
            int c=line.codePointAt(i);
            i+=Character.charCount(c);
            switch (c) {
                case '\n' -> text.append("\\n");
                case '\r' -> text.append("\\r");
                case '\t' -> text.append("\\t");
                default -> {
                    if (Character.isISOControl(c) || c==0x2028 || c==0x2029)
                        text.append("\\u{").append(Integer.toHexString(c)).append('}');
                    else text.appendCodePoint(c);
                }
            }
        }
        text.append(System.lineSeparator());
        if (text.length()>TOTAL_LIMIT) {
            String end=" ... (trace truncated)"+System.lineSeparator();
            text.setLength(TOTAL_LIMIT-end.length());
            text.append(end);
        }
    }
}
