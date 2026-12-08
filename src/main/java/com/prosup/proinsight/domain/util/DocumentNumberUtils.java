package com.prosup.proinsight.domain.util;

public final class DocumentNumberUtils {

    private static final String CPF_FORMAT_REGEX = "^([0-9]{3}\\.[0-9]{3}\\.[0-9]{3}-[0-9]{2}|[0-9]{11})$";
    private static final String CNPJ_FORMAT_REGEX = "^([0-9]{2}\\.[0-9]{3}\\.[0-9]{3}/[0-9]{4}-[0-9]{2}|[0-9]{14})$";

    private DocumentNumberUtils() {
    }

    public static String normalizeDigits(String value) {
        if (value == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            }
        }
        return sb.isEmpty() ? null : sb.toString();
    }

    public static boolean isValidCpf(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (!trimmed.matches(CPF_FORMAT_REGEX)) {
            return false;
        }
        String digits = normalizeDigits(trimmed);
        if (digits == null || digits.length() != 11 || allSameDigits(digits)) {
            return false;
        }

        int sum1 = 0;
        for (int i = 0; i < 9; i++) {
            sum1 += (digits.charAt(i) - '0') * (10 - i);
        }
        int rem1 = sum1 % 11;
        int d1 = rem1 < 2 ? 0 : 11 - rem1;
        if (d1 != (digits.charAt(9) - '0')) {
            return false;
        }

        int sum2 = 0;
        for (int i = 0; i < 10; i++) {
            sum2 += (digits.charAt(i) - '0') * (11 - i);
        }
        int rem2 = sum2 % 11;
        int d2 = rem2 < 2 ? 0 : 11 - rem2;
        return d2 == (digits.charAt(10) - '0');
    }

    public static boolean isValidCnpj(String value) {
        if (value == null) {
            return false;
        }
        String trimmed = value.trim();
        if (!trimmed.matches(CNPJ_FORMAT_REGEX)) {
            return false;
        }
        String digits = normalizeDigits(trimmed);
        if (digits == null || digits.length() != 14 || allSameDigits(digits)) {
            return false;
        }

        int[] weights1 = {5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum1 = 0;
        for (int i = 0; i < 12; i++) {
            sum1 += (digits.charAt(i) - '0') * weights1[i];
        }
        int rem1 = sum1 % 11;
        int d1 = rem1 < 2 ? 0 : 11 - rem1;
        if (d1 != (digits.charAt(12) - '0')) {
            return false;
        }

        int[] weights2 = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};
        int sum2 = 0;
        for (int i = 0; i < 13; i++) {
            sum2 += (digits.charAt(i) - '0') * weights2[i];
        }
        int rem2 = sum2 % 11;
        int d2 = rem2 < 2 ? 0 : 11 - rem2;
        return d2 == (digits.charAt(13) - '0');
    }

    private static boolean allSameDigits(String digits) {
        char first = digits.charAt(0);
        for (int i = 1; i < digits.length(); i++) {
            if (digits.charAt(i) != first) {
                return false;
            }
        }
        return true;
    }
}
