package io.github.mohsammarraie.busmanagement.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.util.StringUtils;

@Configuration(proxyBeanMethods = false)
class MobileSecurityConfiguration {
    static final String CLIENT_ID = "bus-management-mobile";
    static final String AUDIENCE = "bus-management-mobile-api";

    @Bean
    @Order(1)
    SecurityFilterChain mobileAssignments(HttpSecurity http, AuthProperties properties) throws Exception {
        var assignments = PathPatternRequestMatcher.withDefaults()
                .matcher(HttpMethod.GET, "/api/v1/driver/assignments");
        var explicitAuthorization = new AndRequestMatcher(assignments,
                request -> request.getHeader(HttpHeaders.AUTHORIZATION) != null);
        var decoder = NimbusJwtDecoder.withJwkSetUri(
                properties.internalIssuer() + "/protocol/openid-connect/certs").build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.issuer().toString()),
                new JwtClaimValidator<java.util.List<String>>("aud", aud -> aud != null && aud.contains(AUDIENCE)),
                new JwtClaimValidator<String>("azp", CLIENT_ID::equals),
                new JwtClaimValidator<String>("typ", "Bearer"::equals),
                new JwtClaimValidator<String>("sub", StringUtils::hasText)));

        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt ->
                new java.util.ArrayList<>(SecurityConfiguration.roleAuthorities(jwt.getClaimAsStringList("app_roles"))));

        // This read-only chain never accepts a browser session as a fallback for a failed token.
        return http.securityMatcher(explicitAuthorization)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("DRIVER"))
                .oauth2ResourceServer(resource -> resource.jwt(jwt ->
                        jwt.decoder(decoder).jwtAuthenticationConverter(converter)))
                .build();
    }
}
