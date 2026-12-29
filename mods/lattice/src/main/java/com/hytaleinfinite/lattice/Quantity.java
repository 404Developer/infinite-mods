package com.hytaleinfinite.lattice;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Amounts are entered in the units printed beside the control. Parsing is
 * deliberately bounded, including intermediate decimal scales after powers. */
public final class Quantity {
    public static final int LENGTH=64;
    static final String INVALID="Check the number or formula";
    private final String text;
    private int cursor;

    private Quantity(String text) { this.text=text; }

    public static long parse(String input) {
        try { return evaluate(input).setScale(0,RoundingMode.UP).longValueExact(); }
        catch (ArithmeticException error) { throw new NumberFormatException(); }
    }

    /** Evaluate before conversion to an integral number of items or mB. */
    public static BigDecimal evaluate(String input) {
        if (input==null || input.length()>LENGTH) throw new NumberFormatException();
        var reader=new Quantity(input);
        try {
            var result=reader.sum();
            reader.spaces();
            if (reader.cursor!=input.length()) throw new NumberFormatException();
            return result;
        } catch (ArithmeticException error) { throw new NumberFormatException(); }
    }

    /** Fit a non-negative stock amount into a fixed number of characters.
     * Never round stock up. The backing row and tooltip keep the exact value. */
    public static String compact(long amount,int width) {
        if (amount<0 || width<3 || width>20) throw new IllegalArgumentException();
        String digits=Long.toString(amount);
        if (digits.length()<=width) return digits;
        int group=(digits.length()-width+3)/3;
        var scaled=BigDecimal.valueOf(amount,3*group);
        return trim(scaled,width-1)+"KMGTPE".charAt(group-1);
    }

    public static String compact(double amount,int width) {
        if (!Double.isFinite(amount) || amount<0 || amount>=0x1p63) throw new IllegalArgumentException();
        long whole=(long)amount;
        String text=compact(whole,width);
        if (whole==amount || Long.toString(whole).length()>=width) return text;
        String shortForm=trim(BigDecimal.valueOf(amount),width);
        return shortForm.equals(text) ? "~"+text : shortForm;
    }

    private static String trim(BigDecimal number,int width) {
        int whole=Math.max(0,number.precision()-number.scale());
        var cut=number.setScale(Math.max(0,width-whole-1),RoundingMode.DOWN).stripTrailingZeros();
        String text=cut.toPlainString();
        return text.startsWith("0.") ? text.substring(1) : text;
    }

    private char peek() { return cursor<text.length() ? text.charAt(cursor) : 0; }

    private void spaces() {
        while (Character.isWhitespace(peek())) cursor++;
    }

    private boolean take(char token) {
        if (peek()!=token) return false;
        cursor++;
        return true;
    }

    private static BigDecimal bounded(BigDecimal n) {
        if (n.precision()>512 || Math.abs(n.scale())>512) throw new NumberFormatException();
        return n;
    }

    private BigDecimal sum() {
        var result=product();
        while (true) {
            spaces();
            if (take('+')) result=bounded(result.add(product()));
            else if (take('-')) result=bounded(result.subtract(product()));
            else return result;
        }
    }

    private BigDecimal product() {
        var result=signedPower();
        while (true) {
            spaces();
            if (take('*')) result=bounded(result.multiply(signedPower()));
            else if (take('/')) result=bounded(result.divide(signedPower(),8,RoundingMode.FLOOR));
            else return result;
        }
    }

    private BigDecimal signedPower() {
        spaces();
        boolean negative=false;
        while (take('-')) { negative=!negative; spaces(); }
        var result=atom();
        spaces();
        while (take('^')) {
            spaces();
            int n=atom().intValueExact();
            if (n<0 || n>30 || result.abs().compareTo(BigDecimal.valueOf(1_000_000_000))>0)
                throw new NumberFormatException();
            result=bounded(result.stripTrailingZeros().pow(n));
            spaces();
        }
        return negative ? result.negate() : result;
    }

    private BigDecimal atom() {
        BigDecimal value;
        if (take('(')) {
            value=sum();
            if (!take(')')) throw new NumberFormatException();
        } else {
            int start=cursor;
            while (Character.isDigit(peek())) cursor++;
            if (take('.')) while (Character.isDigit(peek())) cursor++;
            value=new BigDecimal(text.substring(start,cursor));
        }
        int power="kmgt".indexOf(Character.toLowerCase(peek()))+1;
        if (power==0) return value;
        cursor++;
        boolean binary=take('i') || take('I');
        return bounded(value.multiply(BigDecimal.valueOf(binary ? 1024 : 1000).pow(power)));
    }
}
