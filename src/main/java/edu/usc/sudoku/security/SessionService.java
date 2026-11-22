package edu.usc.sudoku.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * Starts an authenticated server-side session after login, registration or "play as guest".
 * The session ID is rotated first (session-fixation protection), and a "keep me signed in" cookie
 * is issued only when the player asked for one.
 */
@Component
public class SessionService {

    static final String REMEMBER_ME_PARAMETER = "remember-me";

    private final SecurityContextRepository contextRepository;
    private final RememberMeServices rememberMe;
    private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

    public SessionService(SecurityContextRepository contextRepository, RememberMeServices rememberMe) {
        this.contextRepository = contextRepository;
        this.rememberMe = rememberMe;
    }

    public void establish(Authentication authentication, HttpServletRequest request, HttpServletResponse response,
                          boolean keepSignedIn) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = holder.createEmptyContext();
        context.setAuthentication(authentication);
        holder.setContext(context);
        contextRepository.saveContext(context, request, response);
        if (keepSignedIn && authentication.getPrincipal() instanceof UserPrincipal) {
            rememberMe.loginSuccess(new RememberMeRequested(request), response, authentication);
        } else {
            rememberMe.loginFail(request, response); // clears any cookie left by a previous account
        }
    }

    /** Presents the JSON login's "keep me signed in" choice as the request parameter Spring expects. */
    private static final class RememberMeRequested extends HttpServletRequestWrapper {
        RememberMeRequested(HttpServletRequest request) {
            super(request);
        }

        @Override
        public String getParameter(String name) {
            return REMEMBER_ME_PARAMETER.equals(name) ? "true" : super.getParameter(name);
        }
    }
}
