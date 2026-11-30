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
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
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

/**
 * Refuses a request that would store script-bearing markup, with a 400, before
 * it reaches a controller. What counts as markup is
 * {@link MarkupInjectionDetector}. Read:
 * <ul>
 * <li>query, form and multipart fields, through the request parameters;</li>
 * <li>JSON and YAML bodies (YAML only when Spring can bind it), parsed and
 * decoded the way Spring's converters decode them, so a bracket written as a
 * JSON unicode escape is seen as the bracket it will be stored as, then handed
 * on byte for byte;</li>
 * <li>multipart file parts that hold text, whatever type they declare, since a
 * {@code @RequestPart} string parameter receives any of them.</li>
 * </ul>
 * Not read: binary file parts (images, PDFs, spreadsheets), text, XML and
 * binary request bodies (instrument and interface messages, where one refused
 * message would lose its results), and fields whose name holds a password.
 *
 * It sits in the Spring Security chains after authorization (see
 * {@link SecurityConfig}), so encoding and multipart handling have run and a
 * protected path is only read for an authorised user. On the paths open to
 * everyone, an anonymous body over {@value #ANONYMOUS_BODY_LIMIT} bytes is
 * refused with a 413 instead of being read, so the check cannot be used to make
 * the server buffer large bodies for anyone.
 */
public class SecurityFilter extends OncePerRequestFilter {

    static final String MESSAGE_KEY = "error.request.markupNotAllowed";

    static final int ANONYMOUS_BODY_LIMIT = 1024 * 1024;

    private static final Set<String> BODY_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    enum BodyKind {
        JSON, YAML, TEXT, UNREAD
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        HttpServletRequest forwarded = request;
        Violation violation = null;

        BodyKind kind = BODY_METHODS.contains(request.getMethod()) ? bodyKind(request.getContentType(), false)
                : BodyKind.UNREAD;
        if (kind != BodyKind.UNREAD) {
            boolean anonymous = isAnonymous();
            if (anonymous && request.getContentLengthLong() > ANONYMOUS_BODY_LIMIT) {
                refuseTooLarge(request, response);
                return;
            }
            InputStream in = request.getInputStream();
            byte[] body = anonymous ? in.readNBytes(ANONYMOUS_BODY_LIMIT + 1) : in.readAllBytes();
            if (body.length > ANONYMOUS_BODY_LIMIT && anonymous) {
                refuseTooLarge(request, response);
                return;
            }
            if (body.length > 0) {
                forwarded = new CachedBodyRequest(request, body);
                violation = findInBody(kind, body, declaredCharset(request.getContentType()));
            }
        }
        if (violation == null) {
            violation = findInParameters(request.getParameterMap());
        }
        if (violation == null && isMultipart(request)) {
            violation = findInFileParts(request);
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

    private static void refuseTooLarge(HttpServletRequest request, HttpServletResponse response) throws IOException {
        LogEvent.logWarn(SecurityFilter.class.getSimpleName(), "doFilterInternal",
                "Refused " + request.getMethod() + " " + StringUtil.snipToMaxLength(request.getRequestURI(), 120)
                        + " from " + request.getRemoteAddr() + ": anonymous body over " + ANONYMOUS_BODY_LIMIT
                        + " bytes");
        response.setStatus(HttpServletResponse.SC_REQUEST_ENTITY_TOO_LARGE);
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"The request body is too large.\"}");
    }

    /**
     * JSON is what the application's own pages send, and YAML binds to the same
     * forms. A file part declared otherwise is text when it reads as text (see
     * {@link #findInFileParts}).
     */
    static BodyKind bodyKind(String contentType, boolean filePart) {
        if (contentType == null) {
            return filePart ? BodyKind.TEXT : BodyKind.UNREAD;
        }
        String mediaType = contentType.toLowerCase().split(";", 2)[0].trim();
        if (mediaType.equals("application/json")
                || (mediaType.startsWith("application/") && mediaType.endsWith("+json"))) {
            return BodyKind.JSON;
        }
        if (MarkupInjectionDetector.readsYaml() && (mediaType.equals("application/yaml")
                || (mediaType.startsWith("application/") && mediaType.endsWith("+yaml")))) {
            return BodyKind.YAML;
        }
        return filePart ? BodyKind.TEXT : BodyKind.UNREAD;
    }

    /**
     * Decodes a body as Spring's converters do: a declared charset that is not a
     * Unicode one is used as declared, otherwise JSON's encoding is detected from
     * the bytes.
     */
    static Violation findInBody(BodyKind kind, byte[] body, Charset declared) {
        boolean unicode = declared == null || declared.name().toUpperCase().startsWith("UTF-");
        switch (kind) {
        case JSON:
            return unicode ? MarkupInjectionDetector.findViolationInJson(body)
                    : MarkupInjectionDetector.findViolationInJson(new String(body, declared));
        case YAML:
            return MarkupInjectionDetector
                    .findViolationInYaml(unicode ? body : new String(body, declared).getBytes(StandardCharsets.UTF_8));
        case TEXT:
            String text = new String(body, declared == null ? StandardCharsets.UTF_8 : declared);
            if (text.indexOf('\0') >= 0) {
                return null;
            }
            String rule = MarkupInjectionDetector.findViolationInValue(text);
            return rule == null ? null : new Violation(MarkupInjectionDetector.BODY, rule);
        default:
            return null;
        }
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
        String contentType = request.getContentType();
        return contentType != null && contentType.toLowerCase().startsWith("multipart/");
    }

    /**
     * Parts sent with a file name are left out of the request parameters, yet a
     * {@code @RequestPart} string parameter receives one whatever type it declares,
     * so every file part is read here by its content: JSON or YAML when declared
     * so, otherwise as text decoded with its declared charset. A part holding a NUL
     * character is binary (an image, a PDF, a spreadsheet) and is skipped; neither
     * a JSON reader nor the database accepts that character in text, so skipping it
     * lets nothing through.
     */
    static Violation findInFileParts(HttpServletRequest request) throws IOException {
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
            BodyKind kind = bodyKind(part.getContentType(), true);
            byte[] content;
            try (InputStream in = part.getInputStream()) {
                content = in.readAllBytes();
            }
            Violation violation = findInBody(kind, content, declaredCharset(part.getContentType()));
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
