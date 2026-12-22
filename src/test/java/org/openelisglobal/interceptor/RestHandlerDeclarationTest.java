package org.openelisglobal.interceptor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.BeforeClass;
import org.junit.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.MethodIntrospector.MetadataLookup;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;

/**
 * Every handler that {@link ModuleAuthenticationInterceptor} lets through for
 * any signed-in user has to say who may call it, in a {@code @PreAuthorize} on
 * its method or its class.
 *
 * <p>
 * The handlers that did not when this test was written are listed in
 * {@code security/undeclared-rest-handlers.txt}, and those that admit every
 * signed-in user on purpose in
 * {@code security/any-signed-in-user-rest-handlers.txt}. Both lists have to
 * match the code exactly: a handler missing from a list fails, and so does a
 * line the code has outgrown, so neither list can grow back unnoticed.
 */
public class RestHandlerDeclarationTest {

    private static final String UNDECLARED = "/security/undeclared-rest-handlers.txt";
    private static final String ANY_SIGNED_IN_USER = "/security/any-signed-in-user-rest-handlers.txt";
    private static final Set<String> OPEN_EXPRESSIONS = Set.of("isAuthenticated()", "permitAll()", "permitAll");

    /** "METHOD path" of each undeclared handler, with the Java method behind it. */
    private static final SortedMap<String, String> undeclared = new TreeMap<>();
    private static final SortedMap<String, String> anySignedInUser = new TreeMap<>();
    private static int handlersSeen;

    @BeforeClass
    public static void readHandlers() throws ClassNotFoundException {
        undeclared.clear();
        anySignedInUser.clear();
        handlersSeen = 0;
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        for (BeanDefinition definition : scanner.findCandidateComponents("org.openelisglobal")) {
            // Not initialized: some controllers reach for a live Spring context in a
            // static initializer.
            readHandlers(Class.forName(definition.getBeanClassName(), false,
                    RestHandlerDeclarationTest.class.getClassLoader()));
        }
    }

    @Test
    public void everyHandlerDeclaresWhoMayCallIt() throws IOException {
        assertTrue("No handlers were found, so nothing was checked", handlersSeen > 0);
        assertMatches(UNDECLARED, undeclared, "declare no role. Add @PreAuthorize to the handler or its controller");
    }

    @Test
    public void handlersOpenToAnySignedInUserAreTheRecordedOnes() throws IOException {
        assertMatches(ANY_SIGNED_IN_USER, anySignedInUser,
                "admit any signed-in user. Name the roles that need the handler");
    }

    @Test
    public void aRoleOnAPrivateHandlerDoesNotCount() throws Exception {
        assertEquals("hasRole('ADMIN')", declarationOf(Declared.class, Declared.class.getDeclaredMethod("reachable")));
        assertEquals(null, declarationOf(Declared.class, Declared.class.getDeclaredMethod("hidden")));
    }

    @PreAuthorize("hasRole('ADMIN')")
    private static class Declared {
        public void reachable() {
        }

        private void hidden() {
        }
    }

    private static void readHandlers(Class<?> controller) {
        Map<Method, RequestMapping> handlers = MethodIntrospector.selectMethods(controller,
                (MetadataLookup<RequestMapping>) method -> AnnotatedElementUtils.findMergedAnnotation(method,
                        RequestMapping.class));
        handlers.forEach((method, mapping) -> {
            for (String path : pathsOf(controller, mapping)) {
                if (!ModuleAuthenticationInterceptor.isRestFullPath(path)) {
                    continue;
                }
                handlersSeen++;
                String expression = declarationOf(controller, method);
                SortedMap<String, String> list = expression == null ? undeclared
                        : OPEN_EXPRESSIONS.contains(expression.trim()) ? anySignedInUser : null;
                if (list != null) {
                    list.put(verbsOf(mapping) + " " + path, controller.getName() + "#" + method.getName());
                }
            }
        });
    }

    /**
     * The expression that guards the handler, or null. Spring guards a handler
     * through a subclass proxy, which cannot override a private, static or final
     * method, so an annotation there protects nothing.
     */
    private static String declarationOf(Class<?> controller, Method method) {
        int modifiers = method.getModifiers();
        if (Modifier.isPrivate(modifiers) || Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers)) {
            return null;
        }
        PreAuthorize declaration = AnnotatedElementUtils.findMergedAnnotation(method, PreAuthorize.class);
        if (declaration == null) {
            declaration = AnnotatedElementUtils.findMergedAnnotation(controller, PreAuthorize.class);
        }
        return declaration == null ? null : declaration.value();
    }

    private static Set<String> pathsOf(Class<?> controller, RequestMapping mapping) {
        RequestMapping onClass = AnnotatedElementUtils.findMergedAnnotation(controller, RequestMapping.class);
        Set<String> paths = new TreeSet<>();
        for (String prefix : orBlank(onClass == null ? new String[0] : onClass.path())) {
            for (String path : orBlank(mapping.path())) {
                paths.add(("/" + prefix + "/" + path).replaceAll("/+", "/").replaceAll("(?<=.)/$", ""));
            }
        }
        return paths;
    }

    private static String[] orBlank(String[] paths) {
        return paths.length == 0 ? new String[] { "" } : paths;
    }

    private static String verbsOf(RequestMapping mapping) {
        return mapping.method().length == 0 ? "ANY"
                : List.of(mapping.method()).stream().map(RequestMethod::name).sorted().collect(Collectors.joining(","));
    }

    private static void assertMatches(String resource, SortedMap<String, String> found, String problem)
            throws IOException {
        Set<String> recorded = read(resource);
        Set<String> added = new TreeSet<>(found.keySet());
        added.removeAll(recorded);
        Set<String> gone = new TreeSet<>(recorded);
        gone.removeAll(found.keySet());

        assertTrue("These handlers " + problem + ":\n"
                + added.stream().map(key -> key + "  (" + found.get(key) + ")").collect(Collectors.joining("\n")),
                added.isEmpty());
        assertTrue("These handlers no longer belong in src/test/resources" + resource + ". Delete their lines:\n"
                + String.join("\n", gone), gone.isEmpty());
    }

    private static Set<String> read(String resource) throws IOException {
        try (InputStream in = RestHandlerDeclarationTest.class.getResourceAsStream(resource)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(line -> !line.isBlank())
                    .collect(Collectors.toCollection(TreeSet::new));
        }
    }
}
