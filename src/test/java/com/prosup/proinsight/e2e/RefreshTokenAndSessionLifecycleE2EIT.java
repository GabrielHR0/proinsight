package com.prosup.proinsight.e2e;

import com.prosup.proinsight.infrastructure.persistence.document.RefreshTokenDocument;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("e2e")
@ExtendWith(OutputCaptureExtension.class)
class RefreshTokenAndSessionLifecycleE2EIT extends E2ETestBase {

    private static final Pattern RESET_TOKEN_PATTERN =
            Pattern.compile("Password reset link for ([^:]+): [^\\s?]+\\?token=([A-Za-z0-9_\\-]+)");

    private String extractLastResetToken(CapturedOutput output, String email) {
        Matcher matcher = RESET_TOKEN_PATTERN.matcher(output.getOut() + "\n" + output.getErr());
        String found = null;
        while (matcher.find()) {
            if (email.equalsIgnoreCase(matcher.group(1).trim())) {
                found = matcher.group(2).trim();
            }
        }
        assertThat(found)
                .as("Expected password reset link log for %s", email)
                .isNotBlank();
        return found;
    }

    @Test
    @DisplayName("[T1-F2-01] Full auth lifecycle: register, login by email & username, /auth/me, refresh rotation, logout invalidates JWT & refresh")
    void fullAuthLifecycle_registerLoginMeRefreshLogoutInvalidatesSessions() {
        AuthSession reg = registerUser("f2life");
        assertThat(reg.token()).isNotBlank();
        assertThat(reg.refreshToken()).isNotBlank();

        ResponseEntity<Map> loginByEmail = loginRequest(reg.email(), DEFAULT_PASSWORD, null);
        assertThat(loginByEmail.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(loginByEmail.getBody().get("tokenType")).isEqualTo("Bearer");

        ResponseEntity<Map> loginByUsername = loginRequest(reg.userName(), DEFAULT_PASSWORD, null);
        assertThat(loginByUsername.getStatusCode()).isEqualTo(HttpStatus.OK);
        String jwt1 = (String) loginByUsername.getBody().get("token");
        String rt1 = (String) loginByUsername.getBody().get("refreshToken");

        ResponseEntity<Map> meResp = getMap("/api/v1/auth/me", jwt1, null);
        assertThat(meResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(meResp.getBody().get("userId")).isEqualTo(reg.userId());
        assertThat(meResp.getBody().get("email")).isEqualTo(reg.email());
        assertThat(meResp.getBody().get("userName")).isEqualTo(reg.userName());
        assertThat(meResp.getBody().get("cpf")).isEqualTo(reg.cpf());

        ResponseEntity<Map> refreshResp = refreshRequest(rt1, null);
        assertThat(refreshResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String jwt2 = (String) refreshResp.getBody().get("token");
        String rt2 = (String) refreshResp.getBody().get("refreshToken");
        assertThat(jwt2).isNotBlank();
        assertThat(rt2).isNotBlank().isNotEqualTo(rt1);

        ResponseEntity<Void> logoutResp = restTemplate.exchange(
                "/api/v1/auth/logout", HttpMethod.POST, authEntity(jwt2, null), Void.class);
        assertThat(logoutResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertProblemDetail(getMap("/api/v1/auth/me", jwt2, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rt2, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T1-F2-02] Refresh token reuse detection revokes entire token family and all active JWTs (including second device), returning 401")
    void refreshTokenReuseDetection_revokesEntireTokenFamily() throws InterruptedException {
        AuthSession reg = registerUser("f2reuse");
        AuthSession secondDevice = loginAs(reg.email(), DEFAULT_PASSWORD);
        String jwt1 = reg.token();
        String rt1 = reg.refreshToken();
        String jwtDevice2 = secondDevice.token();
        String rtDevice2 = secondDevice.refreshToken();

        // Warm UserPermissionService cache before reuse detection
        assertThat(getMap("/api/v1/auth/me", jwtDevice2, null).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<Map> firstRefresh = refreshRequest(rt1, null);
        assertThat(firstRefresh.getStatusCode()).isEqualTo(HttpStatus.OK);
        String jwt2 = (String) firstRefresh.getBody().get("token");
        String rt2 = (String) firstRefresh.getBody().get("refreshToken");
        assertThat(rt2).isNotBlank().isNotEqualTo(rt1);

        // Ensure tokenValidAfter > iatMs (ms precision) and standard 1s iat boundary
        Thread.sleep(1100L);

        // Replay already-rotated RT1
        ResponseEntity<Map> reuseAttempt = refreshRequest(rt1, null);
        assertProblemDetail(reuseAttempt, HttpStatus.UNAUTHORIZED);

        // Legitimate successor RT2, second-device RT, and all active JWTs must be invalidated immediately
        assertProblemDetail(refreshRequest(rt2, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rtDevice2, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/auth/me", jwt1, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/auth/me", jwt2, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/auth/me", jwtDevice2, null), HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T1-F2-03] Nonexistent and expired refresh tokens return 401 ProblemDetail")
    void invalidExpiredNonexistentRefreshToken_returns401ProblemJson() {
        AuthSession session = registerUser("f2exp");

        ResponseEntity<Map> unknownResp = refreshRequest("nonexistent-refresh-token-" + UUID.randomUUID(), null);
        assertProblemDetail(unknownResp, HttpStatus.UNAUTHORIZED);

        String expiredRaw = "expired-rt-" + UUID.randomUUID();
        refreshTokenRepository.save(new RefreshTokenDocument(
                sha256Hex(expiredRaw),
                session.userId(),
                Instant.now().minusSeconds(120)
        ));
        ResponseEntity<Map> expiredResp = refreshRequest(expiredRaw, null);
        assertProblemDetail(expiredResp, HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T1-F2-04] Password change requires correct current password and invalidates all active JWTs (including second device) and refresh tokens")
    void passwordChange_revokesRefreshTokensAndBlacklistsActiveJwt() throws InterruptedException {
        AuthSession session = registerUser("f2pwchg");
        AuthSession secondDevice = loginAs(session.email(), DEFAULT_PASSWORD);
        String jwt1 = session.token();
        String jwtDevice2 = secondDevice.token();
        String rt1 = session.refreshToken();

        assertThat(getMap("/api/v1/auth/me", jwtDevice2, null).getStatusCode()).isEqualTo(HttpStatus.OK);
        Thread.sleep(1100L);

        ResponseEntity<Map> wrongCurr = putMap("/api/v1/auth/me/password", Map.of(
                "currentPassword", "Wrong@1234",
                "newPassword", "NewStrong@456"
        ), jwt1, null);
        assertProblemDetail(wrongCurr, HttpStatus.BAD_REQUEST);

        ResponseEntity<Map> okChange = putMap("/api/v1/auth/me/password", Map.of(
                "currentPassword", DEFAULT_PASSWORD,
                "newPassword", "NewStrong@456"
        ), jwt1, null);
        assertThat(okChange.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        assertProblemDetail(getMap("/api/v1/auth/me", jwt1, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/auth/me", jwtDevice2, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rt1, null), HttpStatus.UNAUTHORIZED);
        assertThat(loginRequest(session.email(), DEFAULT_PASSWORD, null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);

        AuthSession newSession = loginAs(session.email(), "NewStrong@456");
        assertThat(newSession.token()).isNotBlank();
        assertThat(getMap("/api/v1/auth/me", newSession.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T1-F2-05] Forgot/reset password via out-of-band log revokes sessions and all active JWTs (including second device) and enforces single-use")
    void forgotAndResetPassword_viaOutOfBandLog_revokesSessionsAndIsSingleUse(CapturedOutput output) throws InterruptedException {
        AuthSession session = registerUser("f2reset");
        AuthSession secondDevice = loginAs(session.email(), DEFAULT_PASSWORD);
        String jwt1 = session.token();
        String rt1 = session.refreshToken();
        String jwtDevice2 = secondDevice.token();
        String rtDevice2 = secondDevice.refreshToken();

        // Warm UserPermissionService cache for second device
        assertThat(getMap("/api/v1/auth/me", jwtDevice2, null).getStatusCode()).isEqualTo(HttpStatus.OK);

        ResponseEntity<String> forgotResp = postString(
                "/api/v1/auth/forgot-password", Map.of("email", session.email()), null, null);
        assertThat(forgotResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(forgotResp.getBody()).isNullOrEmpty();

        String rawResetToken = extractLastResetToken(output, session.email());

        Thread.sleep(1100L);

        ResponseEntity<Map> resetResp = postMap("/api/v1/auth/reset-password", Map.of(
                "token", rawResetToken,
                "newPassword", "Recovered@789"
        ), null, null);
        assertThat(resetResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        // Old JWTs (including second device) and refresh tokens invalidated
        assertProblemDetail(getMap("/api/v1/auth/me", jwt1, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(getMap("/api/v1/auth/me", jwtDevice2, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rt1, null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(rtDevice2, null), HttpStatus.UNAUTHORIZED);

        // Reusing single-use reset token fails
        ResponseEntity<Map> reuseReset = postMap("/api/v1/auth/reset-password", Map.of(
                "token", rawResetToken,
                "newPassword", "RecoveredAgain@789"
        ), null, null);
        assertProblemDetail(reuseReset, HttpStatus.NOT_FOUND);

        assertThat(loginRequest(session.email(), DEFAULT_PASSWORD, null).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        AuthSession recovered = loginAs(session.email(), "Recovered@789");
        assertThat(recovered.token()).isNotBlank();
        assertThat(getMap("/api/v1/auth/me", recovered.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    @DisplayName("[T1-F2-06] Deactivating user via /admin/users/{id}/toggle-active immediately evicts permission cache and blocks JWT, refresh, and login")
    void deactivatedUser_viaAdminToggleActive_immediatelyEvictsCacheAndRejectsRefreshAndLogin() {
        AuthSession victim = registerUser("f2deact");
        // Warm UserPermissionService cache
        assertThat(getMap("/api/v1/auth/me", victim.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);

        AuthSession superAdmin = createSuperAdminSession();
        ResponseEntity<Map> toggleOff = patchMap(
                "/api/v1/admin/users/" + victim.userId() + "/toggle-active",
                Map.of(), superAdmin.token(), null);
        assertThat(toggleOff.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(toggleOff.getBody().get("active")).isEqualTo(false);

        // Immediately rejected without waiting 60s cache TTL
        assertProblemDetail(getMap("/api/v1/auth/me", victim.token(), null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(victim.refreshToken(), null), HttpStatus.UNAUTHORIZED);

        ResponseEntity<Map> loginAttempt = loginRequest(victim.email(), DEFAULT_PASSWORD, null);
        assertThat(loginAttempt.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("[T2-F2-01] Deactivating and reactivating user via /sys-mgmt/v1/users/{id}/toggle-active enforces immediate invalidation and clean recovery")
    void deactivatedUser_viaSysMgmtToggleActive_immediatelyInvalidatesJwtAndRefresh() {
        AuthSession victim = registerUser("f2sysdeact");
        assertThat(getMap("/api/v1/auth/me", victim.token(), null).getStatusCode()).isEqualTo(HttpStatus.OK);

        AuthSession superAdmin = createSuperAdminSession();
        ResponseEntity<Map> disableResp = patchMap(
                "/api/v1/sys-mgmt/v1/users/" + victim.userId() + "/toggle-active",
                Map.of(), superAdmin.token(), null);
        assertThat(disableResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(disableResp.getBody().get("active")).isEqualTo(false);

        assertProblemDetail(getMap("/api/v1/auth/me", victim.token(), null), HttpStatus.UNAUTHORIZED);
        assertProblemDetail(refreshRequest(victim.refreshToken(), null), HttpStatus.UNAUTHORIZED);

        ResponseEntity<Map> enableResp = patchMap(
                "/api/v1/sys-mgmt/v1/users/" + victim.userId() + "/toggle-active",
                Map.of(), superAdmin.token(), null);
        assertThat(enableResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(enableResp.getBody().get("active")).isEqualTo(true);

        AuthSession relogin = loginAs(victim.email(), DEFAULT_PASSWORD);
        assertThat(relogin.token()).isNotBlank();
    }

    @Test
    @DisplayName("[T2-F2-02] After 10 failures /auth/login requires captcha (428) without locking the account; password reset clears counter")
    void accountLockout_blocksLoginAndRefresh_andPasswordResetClearsLockout(CapturedOutput output) {
        AuthSession user = registerUser("f2lock");
        String rt1 = user.refreshToken();

        int max = com.prosup.proinsight.service.RateLimitService.MAX_ATTEMPTS;
        for (int i = 0; i < max; i++) {
            resetRateLimiters();
            ResponseEntity<Map> fail = loginRequest(user.email(), "WrongPass@" + i, null);
            assertThat(fail.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        // Limite atingido: captcha é exigido, sem espera nem bloqueio de conta.
        resetRateLimiters();
        ResponseEntity<Map> captchaLogin = loginRequest(user.email(), DEFAULT_PASSWORD, null);
        assertProblemDetail(captchaLogin, HttpStatus.PRECONDITION_REQUIRED);
        assertThat(captchaLogin.getHeaders().getFirst("X-Captcha-Required")).isEqualTo("true");
        assertThat(captchaLogin.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();

        // Sem bloqueio por tempo, o refresh continua válido.
        resetRateLimiters();
        assertThat(refreshRequest(rt1, null).getStatusCode()).isEqualTo(HttpStatus.OK);

        // Password reset clears failedLoginAttempts & captcha requirement
        resetRateLimiters();
        ResponseEntity<String> forgotResp = postString(
                "/api/v1/auth/forgot-password", Map.of("email", user.email()), null, null);
        assertThat(forgotResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        String resetToken = extractLastResetToken(output, user.email());

        ResponseEntity<Map> resetResp = postMap("/api/v1/auth/reset-password", Map.of(
                "token", resetToken,
                "newPassword", "UnlockedPass@123"
        ), null, null);
        assertThat(resetResp.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);

        AuthSession unlockedLogin = loginAs(user.email(), "UnlockedPass@123");
        assertThat(unlockedLogin.token()).isNotBlank();
    }

    @Test
    @DisplayName("[T2-F2-03] IP and identity rate limiters require captcha (428) after 10 failures and isolate /auth/register 400 validation rejections")
    void loginAndRefreshRateLimiters_requireCaptchaAfterThreshold() {
        AuthSession user = registerUser("f2rl");
        AuthSession pwUser = registerUser("f2rlpw");
        AuthSession isolatedUser = registerUser("f2rliso");
        int max = com.prosup.proinsight.service.RateLimitService.MAX_ATTEMPTS;
        resetRateLimiters();

        for (int i = 0; i < max; i++) {
            ResponseEntity<Map> fail = loginRequest(user.email(), "BadPass@" + i, null);
            assertProblemDetail(fail, HttpStatus.UNAUTHORIZED);
        }
        ResponseEntity<Map> blockedLogin = loginRequest(user.email(), "BadPass@final", null);
        assertProblemDetail(blockedLogin, HttpStatus.PRECONDITION_REQUIRED);
        assertThat(blockedLogin.getHeaders().getFirst("X-Captcha-Required")).isEqualTo("true");
        assertThat(blockedLogin.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isNull();
        assertSecurityNoStoreHeaders(blockedLogin);

        resetRateLimiters();
        String bogusRefresh = "bogus-rl-" + UUID.randomUUID();
        for (int i = 0; i < max; i++) {
            ResponseEntity<Map> fail = refreshRequest(bogusRefresh, null);
            assertProblemDetail(fail, HttpStatus.UNAUTHORIZED);
        }
        ResponseEntity<Map> blockedRefresh = refreshRequest(bogusRefresh, null);
        assertProblemDetail(blockedRefresh, HttpStatus.PRECONDITION_REQUIRED);
        assertThat(blockedRefresh.getHeaders().getFirst("X-Captcha-Required")).isEqualTo("true");
        assertSecurityNoStoreHeaders(blockedRefresh);

        // Verify PUT /api/v1/auth/me/password captcha requirement on repeated wrong currentPassword
        resetRateLimiters();
        for (int i = 0; i < max; i++) {
            ResponseEntity<Map> failPw = putMap("/api/v1/auth/me/password", Map.of(
                    "currentPassword", "WrongPass@" + i,
                    "newPassword", "ValidNewPass@123"
            ), pwUser.token(), null);
            assertProblemDetail(failPw, HttpStatus.BAD_REQUEST);
        }
        ResponseEntity<Map> blockedPw = putMap("/api/v1/auth/me/password", Map.of(
                "currentPassword", "WrongPass@final",
                "newPassword", "ValidNewPass@123"
        ), pwUser.token(), null);
        assertProblemDetail(blockedPw, HttpStatus.PRECONDITION_REQUIRED);
        assertThat(blockedPw.getHeaders().getFirst("X-Captcha-Required")).isEqualTo("true");
        assertSecurityNoStoreHeaders(blockedPw);

        // 6 validation-rejected (400) /auth/register attempts must neither trigger 429 nor starve /login or /refresh
        resetRateLimiters();
        for (int i = 0; i < 6; i++) {
            ResponseEntity<Map> invalidReg = postMap("/api/v1/auth/register", Map.of(
                    "userName", "rlbad_" + uniqueSuffix(),
                    "email", "rlbad_" + uniqueSuffix() + "@proinsight-e2e.test",
                    "password", DEFAULT_PASSWORD,
                    "cpf", "11111111111"
            ), null, null);
            assertProblemDetail(invalidReg, HttpStatus.BAD_REQUEST);
        }
        assertThat(loginRequest(isolatedUser.email(), DEFAULT_PASSWORD, null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        assertThat(refreshRequest(isolatedUser.refreshToken(), null).getStatusCode())
                .isEqualTo(HttpStatus.OK);
        resetRateLimiters();
    }

    @Test
    @DisplayName("[T2-F2-04] Anti-enumeration: /auth/forgot-password returns identical 200 empty response for unknown and existing emails")
    void forgotPassword_antiEnumeration_unknownEmailReturns200Empty() {
        AuthSession existing = registerUser("f2enum");

        ResponseEntity<String> unknownResp = postString(
                "/api/v1/auth/forgot-password",
                Map.of("email", "nobody_" + UUID.randomUUID() + "@proinsight-e2e.test"),
                null, null);
        ResponseEntity<String> existingResp = postString(
                "/api/v1/auth/forgot-password",
                Map.of("email", existing.email()),
                null, null);

        assertThat(unknownResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(existingResp.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(unknownResp.getBody()).isNullOrEmpty();
        assertThat(existingResp.getBody()).isNullOrEmpty();
    }

    @Test
    @DisplayName("[T2-F2-05] Validation boundaries on PATCH /auth/me (duplicate userName), PUT /me/password (short password), and blank refresh token")
    void profileUpdateAndChangePassword_validationBoundaries() {
        AuthSession u1 = registerUser("f2val1");
        AuthSession u2 = registerUser("f2val2");

        ResponseEntity<Map> dupUserName = patchMap("/api/v1/auth/me", Map.of(
                "userName", u1.userName()
        ), u2.token(), null);
        assertProblemDetail(dupUserName, HttpStatus.BAD_REQUEST);

        ResponseEntity<Map> shortPwd = putMap("/api/v1/auth/me/password", Map.of(
                "currentPassword", DEFAULT_PASSWORD,
                "newPassword", "short"
        ), u2.token(), null);
        assertProblemDetail(shortPwd, HttpStatus.BAD_REQUEST);
        assertThat((List<?>) shortPwd.getBody().get("violations")).isNotEmpty();

        ResponseEntity<Map> blankRefresh = refreshRequest("   ", null);
        assertProblemDetail(blankRefresh, HttpStatus.BAD_REQUEST);
    }

    @Test
    @DisplayName("[T2-F2-06] Anti-enumeration: /auth/register returns identical 409 conflict status and generic message for duplicate email, userName, and CPF")
    void register_antiEnumeration_duplicateEmailUserNameAndCpfReturnIdenticalGenericConflict() {
        AuthSession existing = registerUser("f2rega1");

        resetRateLimiters();
        ResponseEntity<Map> dupEmail = postMap("/api/v1/auth/register", Map.of(
                "userName", "a1_email_" + uniqueSuffix(),
                "email", existing.email(),
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf()
        ), null, null);
        assertProblemDetail(dupEmail, HttpStatus.CONFLICT);

        resetRateLimiters();
        ResponseEntity<Map> dupUserName = postMap("/api/v1/auth/register", Map.of(
                "userName", existing.userName(),
                "email", "a1_uname_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", nextValidCpf()
        ), null, null);
        assertProblemDetail(dupUserName, HttpStatus.CONFLICT);

        resetRateLimiters();
        ResponseEntity<Map> dupCpf = postMap("/api/v1/auth/register", Map.of(
                "userName", "a1_cpf_" + uniqueSuffix(),
                "email", "a1_cpf_" + uniqueSuffix() + "@proinsight-e2e.test",
                "password", DEFAULT_PASSWORD,
                "cpf", formatCpf(existing.cpf())
        ), null, null);
        assertProblemDetail(dupCpf, HttpStatus.CONFLICT);

        String emailDetail = ((String) dupEmail.getBody().get("detail")).trim();
        String userNameDetail = ((String) dupUserName.getBody().get("detail")).trim();
        String cpfDetail = ((String) dupCpf.getBody().get("detail")).trim();

        assertThat(userNameDetail).isEqualTo(emailDetail);
        assertThat(cpfDetail).isEqualTo(emailDetail);
        assertThat(emailDetail.toLowerCase(Locale.ROOT))
                .doesNotContain("email", "e-mail", "nome de usuário", "username", "cpf");
    }
}
