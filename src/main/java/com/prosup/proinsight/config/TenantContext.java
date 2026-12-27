package com.prosup.proinsight.config;

import java.util.function.Supplier;

public final class TenantContext {

    private static final ThreadLocal<String> ACADEMIA_ID = new InheritableThreadLocal<>();
    private static final ThreadLocal<Boolean> IN_HTTP_REQUEST = new InheritableThreadLocal<>();
    private static final ThreadLocal<Boolean> SCOPING_BYPASS = new ThreadLocal<>();

    private TenantContext() {}

    public static void setAcademiaId(String academiaId) {
        ACADEMIA_ID.set(academiaId);
    }

    public static String getAcademiaId() {
        return ACADEMIA_ID.get();
    }

    public static void setInHttpRequest(boolean inHttpRequest) {
        IN_HTTP_REQUEST.set(inHttpRequest);
    }

    public static boolean isInHttpRequest() {
        return Boolean.TRUE.equals(IN_HTTP_REQUEST.get());
    }

    public static boolean isScopingBypassed() {
        return Boolean.TRUE.equals(SCOPING_BYPASS.get());
    }

    public static <T> T withoutAcademiaScoping(Supplier<T> action) {
        Boolean previous = SCOPING_BYPASS.get();
        SCOPING_BYPASS.set(Boolean.TRUE);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                SCOPING_BYPASS.remove();
            } else {
                SCOPING_BYPASS.set(previous);
            }
        }
    }

    public static void clear() {
        ACADEMIA_ID.remove();
        IN_HTTP_REQUEST.remove();
        SCOPING_BYPASS.remove();
    }
}
