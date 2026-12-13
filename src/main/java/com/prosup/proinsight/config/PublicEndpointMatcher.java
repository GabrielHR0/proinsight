package com.prosup.proinsight.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.util.UrlPathHelper;

import java.util.List;
import java.util.Set;

final class PublicEndpointMatcher {

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();
    private static final UrlPathHelper URL_PATH_HELPER = createUrlPathHelper();

    private static UrlPathHelper createUrlPathHelper() {
        UrlPathHelper helper = new UrlPathHelper();
        helper.setUrlDecode(true);
        helper.setRemoveSemicolonContent(true);
        return helper;
    }

    private static final Set<String> AUTH_PERMIT_ALL_PATHS = Set.of(
            "/api/v1/auth/login",
            "/api/v1/auth/register",
            "/api/v1/auth/refresh",
            "/api/v1/auth/forgot-password",
            "/api/v1/auth/reset-password",
            "/auth/login",
            "/auth/register",
            "/auth/refresh",
            "/auth/forgot-password",
            "/auth/reset-password"
    );

    private static final Set<String> HEALTH_INFO_PATHS = Set.of(
            "/actuator/health",
            "/actuator/info"
    );

    private static final List<String> CATALOG_GET_PATTERNS = List.of(
            "/api/v1/plans",
            "/api/v1/plans/**",
            "/plans",
            "/plans/**",
            "/api/v1/prices",
            "/api/v1/prices/**",
            "/prices",
            "/prices/**"
    );

    private static final List<String> PRICE_CALCULATE_POST_PATTERNS = List.of(
            "/api/v1/prices/*/calculate",
            "/prices/*/calculate"
    );

    private static final List<String> LAUDO_VERIFICATION_GET_PATTERNS = List.of(
            "/api/v1/laudos/verificacao/**",
            "/laudos/verificacao/**"
    );

    private PublicEndpointMatcher() {
    }

    static boolean isAuthPermitAll(HttpServletRequest request) {
        String path = extractPath(request);
        return AUTH_PERMIT_ALL_PATHS.contains(path);
    }

    static boolean isCatalogOrHealthPermitAll(HttpServletRequest request) {
        String path = extractPath(request);
        if (HEALTH_INFO_PATHS.contains(path)) {
            return true;
        }
        String method = request.getMethod();
        if ("GET".equalsIgnoreCase(method)) {
            for (String pattern : CATALOG_GET_PATTERNS) {
                if (PATH_MATCHER.match(pattern, path)) {
                    return true;
                }
            }
            for (String pattern : LAUDO_VERIFICATION_GET_PATTERNS) {
                if (PATH_MATCHER.match(pattern, path)) {
                    return true;
                }
            }
        }
        if ("POST".equalsIgnoreCase(method)) {
            for (String pattern : PRICE_CALCULATE_POST_PATTERNS) {
                if (PATH_MATCHER.match(pattern, path)) {
                    return true;
                }
            }
        }
        return false;
    }

    static String extractPath(HttpServletRequest request) {
        if (request == null || request.getRequestURI() == null) {
            return "";
        }
        try {
            String path;
            if (request.getContextPath() != null) {
                path = URL_PATH_HELPER.getPathWithinApplication(request);
            } else {
                String cleaned = URL_PATH_HELPER.removeSemicolonContent(request.getRequestURI());
                path = URL_PATH_HELPER.decodeRequestString(request, cleaned);
            }
            return path != null ? path : "";
        } catch (IllegalArgumentException ex) {
            String raw = request.getRequestURI();
            String contextPath = request.getContextPath();
            if (contextPath != null && !contextPath.isEmpty() && raw.startsWith(contextPath)) {
                return raw.substring(contextPath.length());
            }
            return raw;
        }
    }
}
