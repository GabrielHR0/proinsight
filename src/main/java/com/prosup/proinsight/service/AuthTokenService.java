package com.prosup.proinsight.service;

import com.prosup.proinsight.api.dto.response.LoginResponse;
import com.prosup.proinsight.config.JwtTokenProvider;
import com.prosup.proinsight.domain.model.CustomUserDetails;
import com.prosup.proinsight.domain.model.User;
import com.prosup.proinsight.infrastructure.persistence.document.UserDocument;
import com.prosup.proinsight.infrastructure.persistence.mapper.UserMapper;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class AuthTokenService {

    private final CustomUserDetailsService userDetailsService;
    private final RefreshTokenService refreshTokenService;
    private final JwtTokenProvider tokenProvider;

    public AuthTokenService(CustomUserDetailsService userDetailsService,
                            RefreshTokenService refreshTokenService,
                            JwtTokenProvider tokenProvider) {
        this.userDetailsService = userDetailsService;
        this.refreshTokenService = refreshTokenService;
        this.tokenProvider = tokenProvider;
    }

    public LoginResponse issueTokens(UserDocument userDoc) {
        User domainUser = UserMapper.toDomain(userDoc);
        CustomUserDetails userDetails = userDetailsService.toUserDetails(domainUser);
        return buildLoginResponse(userDetails);
    }

    public LoginResponse buildLoginResponse(CustomUserDetails userDetails) {
        var user = userDetails.getUser();
        Map<String, List<String>> academiaPermissoes = buildPermissoesMap(userDetails);

        String refreshToken = refreshTokenService.createRefreshToken(user.getId());
        String jwt = tokenProvider.generateToken(
                new UsernamePasswordAuthenticationToken(userDetails, null, userDetails.getAuthorities()));

        return new LoginResponse(
                jwt,
                refreshToken,
                "Bearer",
                tokenProvider.getExpirationMs() / 1000,
                user.getId(),
                user.getUserName(),
                user.getEmail(),
                academiaPermissoes);
    }

    public static Map<String, List<String>> buildPermissoesMap(CustomUserDetails userDetails) {
        Map<String, List<String>> academiaPermissoes = new HashMap<>();
        if (userDetails.getAcademiaPermissoes() != null) {
            for (var entry : userDetails.getAcademiaPermissoes().entrySet()) {
                academiaPermissoes.put(
                        entry.getKey(),
                        entry.getValue().stream().map(Enum::name).toList());
            }
        }
        return academiaPermissoes;
    }
}
