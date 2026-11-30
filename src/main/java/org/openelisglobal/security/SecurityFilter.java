package org.openelisglobal.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.security.MarkupInjectionDetector.Violation;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriUtils;

/**
 * Refuses a request that would store script-bearing markup, with a 400, before
 * it reaches a controller. What counts as markup is
 * {@link MarkupInjectionDetector}. Every part of a request a controller can
 * bind is read:
 * <ul>
 * <li>query, form and multipart fields, through the request parameters;</li>
 * <li>the body: JSON and YAML (YAML only when Spring can bind it) parsed and
 * decoded the way Spring's converters decode them, any other body read as text,
 * since a {@code @RequestBody String} parameter takes any content type; the
 * body is then handed on byte for byte;</li>
 * <li>multipart file parts, by their content, since a {@code @RequestPart}
 * string parameter takes one whatever type it declares;</li>
 * <li>request headers and the decoded path, which Spring binds into
 * {@code @ModelAttribute} forms.</li>
 * </ul>
 * Text is read in the charset it declares and as UTF-8, so a mislabelled
 * charset hides nothing. Content holding a NUL character is binary (an image, a
 * PDF, a spreadsheet) and is read without the repeated-decoding limit, which
 * its random bytes would trip. Fields, cookies and headers whose name holds a
 * password, and the Authorization header, are not read.
 *
 * It sits in the Spring Security chains after authorization (see
 * {@link SecurityConfig}), so encoding and multipart handling have run and a
 * protected path is only read for an authorised user. The analyzer bridge and
 * ingress chains, where instrument messages arrive, are left out. A body over
 * {@value #BODY_LIMIT} bytes, or over {@value #ANONYMOUS_BODY_LIMIT} bytes (a
 * file part included) on the paths open to everyone, is refused with a 413
 * instead of being read, so the check cannot be used to make the server buffer
 * large bodies.
 */
public class SecurityFilter extends OncePerRequestFilter {

    static final String MESSAGE_KEY = "error.request.markupNotAllowed";

    static final int ANONYMOUS_BODY_LIMIT = 1024 * 1024;

    static final int BODY_LIMIT = 50 * 1024 * 1024;

    private static final Set<String> UNREAD_HEADERS = Set.of("authorization", "cookie", "proxy-authorization");

    /** Marks a file part over the anonymous limit. */
    private static final Violation TOO_LARGE = new Violation("", "too-large");

    enum BodyKind {
        JSON, YAML, FORM, TEXT, UNREAD
    }

    /**
     * The parameters are read first: for a form body Tomcat parses (a POST with the
     * exact form type) that consumes the body, and any other body is then read here
     * whatever the method, since Spring still hands it to a
     * {@code @RequestBody String}.
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpServletRequest forwarded = request;
        boolean anonymous = isAnonymous();
        int limit = anonymous ? ANONYMOUS_BODY_LIMIT : BODY_LIMIT;
        Map<String, String[]> parameters = request.getParameterMap();
        Violation violation = null;

        BodyKind kind = bodyKind(request.getContentType(), false);
        if (kind != BodyKind.UNREAD) {
            if (request.getContentLengthLong() > limit) {
                refuseTooLarge(request, response, limit);
                return;
            }
            byte[] body = request.getInputStream().readNBytes(limit + 1);
            if (body.length > limit) {
                refuseTooLarge(request, response, limit);
                return;
            }
            if (body.length > 0) {
                forwarded = new CachedBodyRequest(request, body);
                violation = findInBody(kind, body, declaredCharset(request.getContentType()));
            }
        }
        if (violation == null) {
            violation = findInParameters(parameters);
        }
        if (violation == null && isMultipart(request)) {
            violation = findInFileParts(request, anonymous ? ANONYMOUS_BODY_LIMIT : Long.MAX_VALUE);
            if (violation == TOO_LARGE) {
                refuseTooLarge(request, response, ANONYMOUS_BODY_LIMIT);
                return;
            }
        }
        if (violation == null) {
            violation = findInHeadersAndPath(request);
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

    private static boolean isAnonymous() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken;
    }

    private static void refuseTooLarge(HttpServletRequest request, HttpServletResponse response, long limit)
            throws IOException {
        LogEvent.logWarn(SecurityFilter.class.getSimpleName(), "doFilterInternal",
                "Refused " + request.getMethod() + " " + StringUtil.snipToMaxLength(request.getRequestURI(), 120)
                        + " from " + request.getRemoteAddr() + ": body over " + limit + " bytes");
        response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"The request body is too large.\"}");
    }

    private static String mediaType(String contentType) {
        return contentType == null ? "" : contentType.toLowerCase(Locale.ROOT).split(";", 2)[0].trim();
    }

    /**
     * JSON and YAML are parsed, and a form body is read as text and as its decoded
     * fields. A multipart request body is read through its parameters and parts
     * instead; any other body, and every file part, is read as text.
     */
    static BodyKind bodyKind(String contentType, boolean filePart) {
        String mediaType = mediaType(contentType);
        if (mediaType.equals("application/json")
                || (mediaType.startsWith("application/") && mediaType.endsWith("+json"))) {
            return BodyKind.JSON;
        }
        if (MarkupInjectionDetector.readsYaml() && (mediaType.equals("application/yaml")
                || (mediaType.startsWith("application/") && mediaType.endsWith("+yaml")))) {
            return BodyKind.YAML;
        }
        if (!filePart && mediaType.startsWith("multipart/")) {
            return BodyKind.UNREAD;
        }
        if (!filePart && mediaType.equals("application/x-www-form-urlencoded")) {
            return BodyKind.FORM;
        }
        return BodyKind.TEXT;
    }

    /**
     * Decodes a body as Spring's converters do: a declared charset that is not a
     * Unicode one is used as declared, otherwise JSON's encoding is detected from
     * the bytes. Text is read in its declared charset and as UTF-8.
     */
    static Violation findInBody(BodyKind kind, byte[] body, Charset declared) {
        boolean unicode = declared == null || declared.name().toUpperCase(Locale.ROOT).startsWith("UTF-");
        switch (kind) {
        case JSON:
            return unicode ? MarkupInjectionDetector.findViolationInJson(body)
                    : MarkupInjectionDetector.findViolationInJson(new String(body, declared));
        case YAML:
            return MarkupInjectionDetector
                    .findViolationInYaml(unicode ? body : new String(body, declared).getBytes(StandardCharsets.UTF_8));
        case FORM:
        case TEXT:
            String rule = findInText(new String(body, StandardCharsets.UTF_8), kind == BodyKind.FORM);
            if (rule == null && declared != null && !declared.equals(StandardCharsets.UTF_8)) {
                rule = findInText(new String(body, declared), kind == BodyKind.FORM);
            }
            return rule == null ? null : new Violation(MarkupInjectionDetector.BODY, rule);
        default:
            return null;
        }
    }

    private static String findInText(String text, boolean form) {
        String rule = findInText(text);
        if (rule != null || !form) {
            return rule;
        }
        for (String field : text.split("&")) {
            int equals = field.indexOf('=');
            String name = equals < 0 ? field : field.substring(0, equals);
            String value = equals < 0 ? "" : field.substring(equals + 1);
            try {
                name = URLDecoder.decode(name, StandardCharsets.UTF_8);
                value = URLDecoder.decode(value, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException undecodable) {
                continue;
            }
            if (MarkupInjectionDetector.isUninspectedName(name)) {
                continue;
            }
            rule = findInText(name);
            if (rule == null) {
                rule = findInText(value);
            }
            if (rule != null) {
                return rule;
            }
        }
        return null;
    }

    private static String findInText(String text) {
        return text.indexOf('\0') >= 0 ? MarkupInjectionDetector.findViolationInBinary(text)
                : MarkupInjectionDetector.findViolationInValue(text);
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

    private static boolean isMultipart(HttpServletRequest request) {
        return mediaType(request.getContentType()).startsWith("multipart/");
    }

    /**
     * Parts sent with a file name are left out of the request parameters, yet a
     * {@code @RequestPart} string parameter receives one whatever type it declares,
     * so every file part is read here by its content.
     */
    static Violation findInFileParts(HttpServletRequest request, long partLimit) throws IOException {
        Iterable<Part> parts;
        try {
            parts = request.getParts();
        } catch (ServletException | IllegalStateException unreadable) {
            return null;
        }
        for (Part part : parts) {
            if (part.getSubmittedFileName() == null || MarkupInjectionDetector.isUninspectedName(part.getName())) {
                continue;
            }
            if (part.getSize() > partLimit) {
                return TOO_LARGE;
            }
            byte[] content;
            try (InputStream in = part.getInputStream()) {
                content = in.readAllBytes();
            }
            Violation violation = findInBody(bodyKind(part.getContentType(), true), content,
                    declaredCharset(part.getContentType()));
            if (violation != null) {
                return new Violation(part.getName(), violation.rule());
            }
        }
        return null;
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

    /**
     * Spring binds request headers and path variables into {@code @ModelAttribute}
     * forms by name, so both are read like fields.
     */
    static Violation findInHeadersAndPath(HttpServletRequest request) {
        for (String name : Collections.list(request.getHeaderNames())) {
            if (UNREAD_HEADERS.contains(name.toLowerCase(Locale.ROOT))
                    || MarkupInjectionDetector.isUninspectedName(name)) {
                continue;
            }
            for (String value : Collections.list(request.getHeaders(name))) {
                String rule = MarkupInjectionDetector.findViolationInValue(value);
                if (rule != null) {
                    return new Violation("header " + name, rule);
                }
            }
        }
        String uri = request.getRequestURI();
        if (uri != null) {
            String path;
            try {
                path = UriUtils.decode(uri, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException undecodable) {
                path = uri;
            }
            for (String segment : path.split("/")) {
                String rule = MarkupInjectionDetector.findViolationInValue(segment);
                if (rule != null) {
                    return new Violation("[path]", rule);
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
