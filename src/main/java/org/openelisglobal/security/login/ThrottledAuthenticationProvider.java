package org.openelisglobal.security.login;

import org.openelisglobal.security.LoginAttemptTracker;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.WebAuthenticationDetails;

/**
 * Checks a local password within the {@link LoginAttemptTracker} limits. Form
 * sign-in, HTTP Basic and the analyzer ingress all authenticate here, so none
 * of them can be used to guess past the limits of another.
 */
public class ThrottledAuthenticationProvider extends DaoAuthenticationProvider {

    private final LoginAttemptTracker tracker;

    public ThrottledAuthenticationProvider(LoginAttemptTracker tracker) {
        this.tracker = tracker;
    }

    @Override
    public Authentication authenticate(Authentication authentication) throws AuthenticationException {
        String loginName = authentication.getName();
        String client = authentication.getDetails() instanceof WebAuthenticationDetails details
                ? details.getRemoteAddress()
                : null;
        try (LoginAttemptTracker.Attempt attempt = tracker.tryAcquire(loginName, client)) {
            if (attempt == null) {
                throw new LoginThrottledException(tracker.windowMinutes());
            }
            Authentication result;
            try {
                result = super.authenticate(authentication);
            } catch (CredentialsExpiredException | InternalAuthenticationServiceException e) {
                // The password was right, or was never checked: neither is a guess.
                throw e;
            } catch (AuthenticationException e) {
                tracker.recordFailure(loginName, client);
                throw e;
            }
            tracker.recordSuccess(loginName);
            return result;
        }
    }
}
