package org.openelisglobal.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.security.MarkupInjectionDetector.Violation;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a request that would store script-bearing markup, with a 400, before
 * it reaches a controller. Form, query and multipart fields are read through
 * the request parameters. A JSON body is parsed, decoded the way Spring's JSON
 * converter decodes it (so escaped forms such as {@code <script} are seen as
 * they will be stored), and then handed on unchanged. File parts, text, XML and
 * binary bodies, and fields whose name holds a password are not inspected. What
 * counts as markup is {@link MarkupInjectionDetector}.
 *
 * It sits in the Spring Security chains after authorization (see
 * {@link SecurityConfig}), so the character encoding and multipart handling
 * have already run and only authorised requests are read.
 */
public class SecurityFilter extends OncePerRequestFilter {

    static final String MESSAGE_KEY = "error.request.markupNotAllowed";

    private static final Set<String> BODY_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpServletRequest forwarded = request;
        Violation violation = null;

        if (isJsonBody(request)) {
            byte[] body = request.getInputStream().readAllBytes();
            if (body.length > 0) {
                forwarded = new CachedBodyRequest(request, body);
                violation = findInJson(body, declaredCharset(request.getContentType()));
            }
        }
        if (violation == null) {
            violation = findInParameters(request.getParameterMap());
        }

        if (violation != null) {
            LogEvent.logWarn(getClass().getSimpleName(), "doFilterInternal",
                    "Refused " + request.getMethod() + " " + StringUtil.snipToMaxLength(request.getRequestURI(), 120)
                            + " from " + request.getRemoteAddr() + ": field "
                            + StringUtil.snipToMaxLength(violation.field(), 80) + " holds markup (" + violation.rule()
                            + ")");
            response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            response.setContentType("application/json");
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.getWriter().write("{\"error\":\"The request contains markup that is not allowed in a field.\","
                    + "\"messageKey\":\"" + MESSAGE_KEY + "\"}");
            return;
        }
        chain.doFilter(forwarded, response);
    }

    /**
     * JSON is what the application's own pages send. Text and XML bodies come from
     * instruments and interfaces (ASTM and HL7 messages, FHIR XML), where a whole
     * multi-record message read as one value could be refused and its results lost,
     * so they are left to their importers.
     */
    private static boolean isJsonBody(HttpServletRequest request) {
        String contentType = request.getContentType();
        if (contentType == null || !BODY_METHODS.contains(request.getMethod())) {
            return false;
        }
        String mediaType = contentType.toLowerCase().split(";", 2)[0].trim();
        return mediaType.equals("application/json")
                || (mediaType.startsWith("application/") && mediaType.endsWith("+json"));
    }

    /**
     * Decodes a JSON body as Spring's JSON converter does: a declared charset that
     * is not a Unicode one is used as declared, otherwise the encoding is detected
     * from the bytes.
     */
    static Violation findInJson(byte[] body, Charset declared) {
        boolean unicode = declared == null || declared.name().toUpperCase().startsWith("UTF-");
        return unicode ? MarkupInjectionDetector.findViolationInJson(body)
                : MarkupInjectionDetector.findViolationInJson(new String(body, declared));
    }

    /**
     * The charset a content type declares, or {@code null} when it declares none or
     * one this JVM cannot decode (the request's own reader fails on that too).
     */
    static Charset declaredCharset(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        try {
            return MediaType.parseMediaType(contentType).getCharset();
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    static Violation findInParameters(Map<String, String[]> parameters) {
        for (Map.Entry<String, String[]> parameter : parameters.entrySet()) {
            String name = parameter.getKey();
            if (MarkupInjectionDetector.isUninspectedName(name)) {
                continue;
            }
            String nameRule = MarkupInjectionDetector.findViolation(name);
            if (nameRule != null) {
                return new Violation(name, nameRule);
            }
            if (parameter.getValue() == null) {
                continue;
            }
            for (String value : parameter.getValue()) {
                String rule = MarkupInjectionDetector.findViolationInValue(value);
                if (rule != null) {
                    return new Violation(name, rule);
                }
            }
        }
        return null;
    }

    /** Hands the already-read body on to the controller byte for byte. */
    static final class CachedBodyRequest extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBodyRequest(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream source = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override
                public int read() {
                    return source.read();
                }

                @Override
                public int read(byte[] buffer, int offset, int length) {
                    return source.read(buffer, offset, length);
                }

                @Override
                public boolean isFinished() {
                    return source.available() == 0;
                }

                @Override
                public boolean isReady() {
                    return true;
                }

                @Override
                public void setReadListener(ReadListener listener) {
                    throw new UnsupportedOperationException("The body has already been read");
                }
            };
        }

        @Override
        public BufferedReader getReader() {
            String encoding = getCharacterEncoding();
            Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
    }
}
