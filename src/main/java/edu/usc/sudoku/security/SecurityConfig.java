package edu.usc.sudoku.security;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.logout.LogoutHandler;
import org.springframework.security.web.authentication.rememberme.TokenBasedRememberMeServices;
import org.springframework.security.web.authentication.rememberme.TokenBasedRememberMeServices.RememberMeTokenAlgorithm;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.web.socket.CloseStatus;

import edu.usc.sudoku.account.UserRepository;
import edu.usc.sudoku.config.AppSettingsRepository;
import edu.usc.sudoku.config.SudokuProperties;
import edu.usc.sudoku.web.ConnectionRegistry;

/**
 * Who may call what. Pages, the leaderboard and sign-in endpoints are public; profiles need an
 * account; the game socket needs an account or a guest session. Sessions are server-side
 * (JSESSIONID cookie), state-changing requests carry a CSRF token, and the WebSocket only accepts
 * same-origin connections.
 */
@Configuration
public class SecurityConfig {

    private static final String PASSWORD_ENCODING = "pbkdf2@SpringSecurity_v5_8";

    private static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self' 'unsafe-inline'",
            "img-src 'self' data:",
            "font-src 'self'",
            "connect-src 'self' ws: wss:",
            "object-src 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            "frame-ancestors 'none'");

    /**
     * Salted PBKDF2-HMAC-SHA256 (310,000 iterations). Unlike bcrypt it has no 72-byte input limit,
     * so long Unicode passphrases are hashed in full. Hashes are prefixed with the algorithm ID so
     * they can be upgraded later.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new DelegatingPasswordEncoder(PASSWORD_ENCODING,
                Map.of(PASSWORD_ENCODING, Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8()));
    }

    @Bean
    public UserDetailsService userDetailsService(UserRepository users) {
        return new LoginUserDetailsService(users);
    }

    /** Checks username/email + password for the JSON login endpoint. */
    @Bean
    public AuthenticationManager authenticationManager(UserDetailsService userDetailsService, PasswordEncoder encoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(encoder);
        return new ProviderManager(provider);
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /**
     * "Keep me signed in": a signed cookie valid for {@code sudoku.security.remember-me-validity}.
     * The signing key is generated once and stored in the database so cookies survive restarts;
     * changing the password invalidates every cookie because the password hash is part of the signature.
     */
    @Bean
    public TokenBasedRememberMeServices rememberMeServices(UserRepository users, AppSettingsRepository settings,
                                                           SudokuProperties properties) {
        String key = settings.getOrCreate("remember_me_key", SecurityConfig::randomKey);
        TokenBasedRememberMeServices services = new TokenBasedRememberMeServices(key,
                new LoginUserDetailsService.ById(users), RememberMeTokenAlgorithm.SHA256);
        services.setTokenValiditySeconds((int) properties.security().rememberMeValidity().toSeconds());
        services.setParameter(SessionService.REMEMBER_ME_PARAMETER);
        return services;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, SecurityContextRepository contextRepository,
                                                   TokenBasedRememberMeServices rememberMe,
                                                   ConnectionRegistry connections) throws Exception {
        LogoutHandler closeGameSocket = (request, response, authentication) -> {
            String playerKey = CurrentPlayer.playerKey(authentication);
            if (playerKey != null) {
                connections.disconnect(playerKey, CloseStatus.NORMAL.withReason("Signed out"));
            }
        };
        http
                .csrf(csrf -> csrf.spa())
                .securityContext(context -> context.securityContextRepository(contextRepository))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/", "/index.html", "/favicon.svg", "/css/**", "/js/**", "/fonts/**",
                                "/img/**", "/error").permitAll()
                        .requestMatchers("/api/csrf", "/api/session", "/api/catalog", "/api/leaderboard",
                                "/api/auth/**").permitAll()
                        .requestMatchers("/ws").hasAnyRole("USER", "GUEST")
                        .requestMatchers("/api/profile/**", "/api/users/**").hasRole("USER")
                        .anyRequest().authenticated())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, e) ->
                                writeError(response, HttpStatus.UNAUTHORIZED, "Please sign in.", "unauthenticated"))
                        .accessDeniedHandler((request, response, e) -> {
                            if (e instanceof CsrfException) {
                                writeError(response, HttpStatus.FORBIDDEN,
                                        "Your session token expired. Please try again.", "csrf");
                            } else {
                                writeError(response, HttpStatus.FORBIDDEN,
                                        "You need an account to do that.", "forbidden");
                            }
                        }))
                .rememberMe(remember -> remember.rememberMeServices(rememberMe).key(rememberMe.getKey()))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .addLogoutHandler(closeGameSocket)
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionFixation(fixation -> fixation.changeSessionId()))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(CONTENT_SECURITY_POLICY))
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.SAME_ORIGIN)));
        return http.build();
    }

    private static void writeError(jakarta.servlet.http.HttpServletResponse response, HttpStatus status,
                                   String message, String code) throws java.io.IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\",\"code\":\"" + code + "\"}");
    }

    private static String randomKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
