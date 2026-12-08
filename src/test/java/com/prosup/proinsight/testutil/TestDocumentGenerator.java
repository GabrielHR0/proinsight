package com.prosup.proinsight.testutil;

import java.util.concurrent.atomic.AtomicInteger;

public final class TestDocumentGenerator {

    private static final AtomicInteger SEQUENCE = new AtomicInteger(10_000);

    private TestDocumentGenerator() {
    }

    public static String nextValidCpf() {
        int seq = SEQUENCE.getAndIncrement();
        String base = String.format("%09d", seq);
        if (allSameDigits(base)) {
            base = String.format("%09d", SEQUENCE.getAndIncrement());
        }

        int sum1 = 0;
        for (int i = 0; i < 9; i++) {
            sum1 += (base.charAt(i) - '0') * (10 - i);
        }
        int rem1 = sum1 % 11;
        int d1 = rem1 < 2 ? 0 : 11 - rem1;

        String withD1 = base + d1;
        int sum2 = 0;
        for (int i = 0; i < 10; i++) {
            sum2 += (withD1.charAt(i) - '0') * (11 - i);
        }
        int rem2 = sum2 % 11;
        int d2 = rem2 < 2 ? 0 : 11 - rem2;

        return withD1 + d2;
    }

    public static String formatCpf(String digits11) {
        if (digits11 == null || digits11.length() != 11) {
            throw new IllegalArgumentException("Expected 11-digit CPF, got: " + digits11);
        }
        return digits11.substring(0, 3) + "."
                + digits11.substring(3, 6) + "."
                + digits11.substring(6, 9) + "-"
                + digits11.substring(9, 11);
    }

    public static String nextValidCnpj() {
        int seq = SEQUENCE.getAndIncrement();
        String base = String.format("%08d", seq) + "0001";

        int[] weights1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum1 = 0;
        for (int i = 0; i < 12; i++) {
            sum1 += (base.charAt(i) - '0') * weights1[i];
        }
        int rem1 = sum1 % 11;
        int d1 = rem1 < 2 ? 0 : 11 - rem1;

        String withD1 = base + d1;
        int[] weights2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum2 = 0;
        for (int i = 0; i < 13; i++) {
            sum2 += (withD1.charAt(i) - '0') * weights2[i];
        }
        int rem2 = sum2 % 11;
        int d2 = rem2 < 2 ? 0 : 11 - rem2;

        return withD1 + d2;
    }

    public static String formatCnpj(String digits14) {
        if (digits14 == null || digits14.length() != 14) {
            throw new IllegalArgumentException("Expected 14-digit CNPJ, got: " + digits14);
        }
        return digits14.substring(0, 2) + "."
                + digits14.substring(2, 5) + "."
                + digits14.substring(5, 8) + "/"
                + digits14.substring(8, 12) + "-"
                + digits14.substring(12, 14);
    }

    private static boolean allSameDigits(String value) {
        char first = value.charAt(0);
        for (int i = 1; i < value.length(); i++) {
            if (value.charAt(i) != first) {
                return false;
            }
        }
        return true;
    }
}
