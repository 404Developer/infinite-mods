package com.hytaleinfinite.selftest;

import com.hytaleinfinite.lattice.Quantity;
import java.math.BigDecimal;
import java.util.Map;

final class LatticeQuantityTests {
    private static BigDecimal parsed(String text) {
        try { return Quantity.evaluate(text).stripTrailingZeros(); }
        catch (NumberFormatException invalid) { return null; }
    }

    /** Replace just the preceding literal or complete group with its scaled
     * equivalent. Invalid insertion points must fail, even near a sign or space. */
    private static BigDecimal expected(String formula,int offset,long scale) {
        if (offset==0) return null;
        int start=offset-1;
        char previous=formula.charAt(start);
        if (previous==')') {
            int depth=1;
            while (start>0 && depth!=0) {
                char c=formula.charAt(--start);
                if (c=='(') depth--;
                else if (c==')') depth++;
            }
            if (depth!=0) return null;
        } else {
            if (!Character.isDigit(previous)) return null;
            if (offset<formula.length() && numeric(formula.charAt(offset))) return null;
            while (start>0 && numeric(formula.charAt(start-1))) start--;
        }
        return parsed(formula.substring(0,start)+"("+formula.substring(start,offset)+"*"+scale+")"+formula.substring(offset));
    }
    private static boolean numeric(char c) { return c=='.' || Character.isDigit(c); }

    private static void suffixes(SelfTest test) {
        String[] formulae={"7+8","9 *3 ","4 + 7 * 2","8 - 4","2/7","12.5 + 0.5","6 - -3",
            "5+2*8*4","8/0","7/(5-5)","4 * 9 + 1 - 7/2","4 + (6*(3*(7+2)))","branch","3+ 1 1",
            "2 + +7","12e3","-9 -3","- (3 + 4)","6*-1","4-4","-   6","-8","- - - 3","-(-(-(-9)))",
            "7--3","-(3+2","NaN","2 / 0","72/6","-4^2","3^2*8","6^2.5","7^34","3^2^3",
            "2^30^30^30","3^-2","0","(3-3)","-(3.5*2)"};
        int trials=0;
        String problem=null;
        long metric=1,binary=1;
        for (String pair:new String[]{"Kk","Mm","Gg","Tt"}) {
            metric*=1000;
            binary*=1024;
            for (char letter:pair.toCharArray()) for (String tail:new String[]{"","I","i"}) {
                String token=letter+tail;
                long scale=tail.isEmpty() ? metric : binary;
                for (String text:formulae) for (int i=0;i<=text.length();i++) {
                    String expression=text.substring(0,i)+token+text.substring(i);
                    var expected=expected(text,i,scale);
                    var actual=parsed(expression);
                    trials++;
                    if (problem==null && !java.util.Objects.equals(actual,expected)) problem=expression+" = "+actual+" vs "+expected;
                }
                for (String text:new String[]{"#","+(#)","-#","4 #","7 #+9","#(3+2)","2#3","2#(8)",
                        "(3) #","4##","(2#","2)#","(#2)","2#)","5#iI"}) {
                    String expression=text.replace("#",token);
                    trials++;
                    if (problem==null && parsed(expression)!=null) problem=expression;
                }
                if (problem==null && (Quantity.parse("1"+token)!=scale || Quantity.parse("1.25"+token)!=scale*5/4
                    || Quantity.parse("4*(2+1)"+token)!=scale*12 || Quantity.parse("0"+token)!=0)) problem=token;
            }
        }
        for (String text:new String[]{"I","i","4iK","(6)I","2ib","5kiI","5ki2","5i2","4Tib"})
            if (problem==null && parsed(text)!=null) problem=text;
        test.expect(problem==null,"Lattice arithmetic • "+trials+" suffix positions and malformed tokens"+(problem==null ? "" : "  "+problem));
    }

    private static void display(SelfTest test) {
        long[] values={0,179,1064,9999,12590,184300,6240000,29123456,765432100,Integer.MAX_VALUE,Long.MAX_VALUE};
        String[] narrow={"0","179","1K","9K","12K",".1M","6M","29M",".7G","2G","9E"};
        String[] wide={"0","179","1064","9999","12K","184K","6.2M","29M","765M","2.1G","9.2E"};
        boolean exact=true;
        for (int i=0;i<values.length;i++) {
            exact&=narrow[i].equals(Quantity.compact(values[i],3)) && wide[i].equals(Quantity.compact(values[i],4));
            if (values[i]<Long.MAX_VALUE) exact&=wide[i].equals(Quantity.compact(values[i]+.18,4)) || values[i]<1000;
        }
        test.expect(exact,"Lattice counters • integer limits, three and four characters, decimal scaling through exa");
        boolean small=Quantity.compact(.0003,3).equals("~0") && Quantity.compact(.5748,3).equals(".57")
            && Quantity.compact(.5748,4).equals(".574") && Quantity.compact(9.008,3).equals("~9")
            && Quantity.compact(10.123,3).equals("~10") && Quantity.compact(10.123,4).equals("10.1")
            && Quantity.compact(123.7,3).equals("123") && Quantity.compact(8.77,4).equals("8.77")
            && Quantity.compact(8.,4).equals("8") && Quantity.compact(999.05,4).equals("~999");
        test.expect(small,"Lattice counters • fractional truncation and approximation below the visible precision");
        int failures=0;
        for (long number:new long[]{-1,-12458,Long.MIN_VALUE}) {
            try { Quantity.compact(number,3); }
            catch (IllegalArgumentException rejected) { failures++; }
        }
        for (double number:new double[]{-9.8,Double.NaN,Double.POSITIVE_INFINITY}) {
            try { Quantity.compact(number,4); }
            catch (IllegalArgumentException rejected) { failures++; }
        }
        test.expect(failures==6,"Lattice counters • reject negative counts and non-finite readings");
    }

    static void run(SelfTest test) {
        suffixes(test);
        display(test);
        test.expect(Quantity.evaluate("2/3").toPlainString().equals("0.66666666")
            && Quantity.evaluate("-2/3").toPlainString().equals("-0.66666667")
            && Quantity.evaluate("7/4*1.5k").compareTo(BigDecimal.valueOf(2625))==0
            && Quantity.evaluate("2^3^4").longValueExact()==4096
            && Quantity.evaluate("1T * 1T").equals(BigDecimal.TEN.pow(24))
            && parsed("100/0")==null,"Lattice arithmetic • decimal results before conversion to whole units");
        var examples=Map.ofEntries(
            Map.entry("5 * 3 - (1 + 2)",12L),Map.entry("-(2^3 + 5)",-13L),
            Map.entry("-3^2",-9L),Map.entry("4^2^2",256L),Map.entry("--2",2L),
            Map.entry("1.25K+500",1750L),Map.entry("(6-2)mI",4L<<20),
            Map.entry("11 / 4",3L),Map.entry("-8/3",-3L),Map.entry("6.4/2.0*10",32L),
            Map.entry("500G - 0.25t",250000000000L),Map.entry("0.125Ti/2Gi",64L),
            Map.entry("3^0",1L),Map.entry("0.25 * (1Ki+1ki)",512L),
            Map.entry("-9223372036854775808",Long.MIN_VALUE),Map.entry("9223372036854775807",Long.MAX_VALUE));
        boolean valid=true;
        for (var e:examples.entrySet()) {
            try { valid&=Quantity.parse(e.getKey())==e.getValue(); }
            catch (NumberFormatException invalid) { valid=false; }
        }
        test.expect(valid,"Lattice arithmetic • precedence, signs, fractions, powers, suffixes and long bounds");
        boolean refused=true;
        for (String text:new String[]{""," ",")3(","-","3.*","8/0","1/(-1+1)","2^31","0^-1","5^1.1",
            "1.2.3","2 3","2+ +3","(2)(3)","7Kii","3tM","9223372036854775808","10e4","3 k",
            "0".repeat(65),"1".repeat(64),"0.1^30^30^30^30","(9999999999999)^3"}) {
            try { Quantity.parse(text); refused=false; }
            catch (NumberFormatException expected) {}
        }
        test.expect(refused,"Lattice arithmetic • malformed or excessive calculations cannot become quantities");
    }
}
