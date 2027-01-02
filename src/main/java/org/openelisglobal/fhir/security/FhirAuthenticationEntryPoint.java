package org.openelisglobal.fhir.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * Answers an unauthenticated FHIR request with 401 and an R4 OperationOutcome
 * instead of the login page redirect the browser UI uses.
 *
 * <p>
 * A FHIR client that is not a browser cannot follow a redirect to a login form,
 * and the guide lists the redirect as a conformance gap (Known Issue 32,
 * OGC-1405). The body is a fixed, small OperationOutcome: it carries no patient
 * data, and the request never reached a provider.
 */
public class FhirAuthenticationEntryPoint implements AuthenticationEntryPoint {

    static final String CONTENT_TYPE = "application/fhir+json";

    static final String BODY = "{\"resourceType\":\"OperationOutcome\",\"issue\":[{\"severity\":\"error\","
            + "\"code\":\"login\",\"diagnostics\":\"Authentication is required. Send a request with a valid "
            + "session or credential.\"}]}";

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException authException) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(CONTENT_TYPE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(BODY);
        response.getWriter().flush();
    }
}
