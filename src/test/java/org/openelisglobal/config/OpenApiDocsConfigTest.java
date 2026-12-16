package org.openelisglobal.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.Test;
import org.openelisglobal.AppTestConfig;
import org.openelisglobal.BaseTestConfig;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.IsolatedDatabase;
import org.openelisglobal.provider.controller.rest.ProviderRestController;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Property ON: the spec is served and covers exactly the Provider REST
 * controllers (org.openelisglobal.provider.controller.rest). Admin/non-admin
 * access is tested in ModuleAuthenticationInterceptorApiDocsTest, because this
 * base class builds MockMvc without the security chain and the interceptor.
 */
// AppTestConfig excludes the config package from scanning, so register it here.
@ContextConfiguration(inheritLocations = false, classes = { AppTestConfig.class, OpenApiDocsConfigTest.TestConfig.class,
        OpenApiDocsConfig.class })
@TestPropertySource(properties = "org.openelisglobal.apidocs.enabled=true")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@IsolatedDatabase
public class OpenApiDocsConfigTest extends BaseWebContextSensitiveTest {

    /**
     * This class's configuration makes Spring start a context of its own in the
     * middle of a shard, after earlier classes have truncated tables that startup
     * reads ({@code site_information}), so it starts against its own freshly
     * migrated database.
     */
    @Configuration
    public static class TestConfig extends BaseTestConfig {
        private final PostgreSQLContainer<?> database = new PostgreSQLContainer<>("postgres:14.4");

        @Override
        protected PostgreSQLContainer<?> databaseContainer() {
            return database;
        }

        @PreDestroy
        public void stopDatabase() {
            database.stop();
        }
    }

    /**
     * Every path of ProviderRestController, ProviderMenuRestController and
     * ProviderTitleAdminRestController.
     */
    private static final Set<String> PROVIDER_REST_PATHS = Set.of("/rest/Provider/raw/{id}",
            "/rest/Provider/Person/{id}", "/rest/Provider/FhirUuid", "/rest/provider/search", "/rest/ProviderMenu",
            "/rest/SearchProviderMenu", "/rest/DeleteProvider", "/rest/admin/provider-titles",
            "/rest/admin/provider-titles/{id}", "/rest/admin/provider-titles/{id}/active");

    /**
     * 11 endpoints on 10 paths: /rest/admin/provider-titles has both GET and POST.
     */
    private static final int PROVIDER_REST_OPERATIONS = 11;

    private static final Set<String> HTTP_METHODS = Set.of("get", "post", "put", "patch", "delete", "head", "options",
            "trace");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    public void providerGroupIsScopedToTheProviderRestPackage() {
        GroupedOpenApi group = webApplicationContext.getBean(GroupedOpenApi.class);

        assertEquals(OpenApiDocsConfig.PROVIDER_GROUP, group.getGroup());
        assertEquals(List.of(OpenApiDocsConfig.PROVIDER_REST_PACKAGE), group.getPackagesToScan());
    }

    // Inversion test: springdoc ignores a group's packagesToScan while the global
    // list is set, so the method filter is what keeps each group to its own module.
    // Without the filter, allMatch over no filters is true and the second assert
    // fails.
    @Test
    public void moduleGroupFilterKeepsOnlyItsOwnPackage() throws Exception {
        GroupedOpenApi group = OpenApiDocsConfig.ProviderGroupConfig.moduleGroup("provider",
                OpenApiDocsConfig.PROVIDER_REST_PACKAGE);
        Method providerHandler = Arrays.stream(ProviderRestController.class.getDeclaredMethods())
                .filter(method -> method.isAnnotationPresent(GetMapping.class)).findFirst().orElseThrow();
        Method otherPackageMethod = OpenApiDocsConfig.class.getMethod("openElisOpenApi");

        assertTrue(group.getOpenApiMethodFilters().stream().allMatch(f -> f.isMethodToInclude(providerHandler)));
        assertFalse(group.getOpenApiMethodFilters().stream().allMatch(f -> f.isMethodToInclude(otherPackageMethod)));
    }

    // Inversion test: an exact set, so a missing provider endpoint or any endpoint
    // from another package fails it.
    @Test
    public void providerSpecDocumentsExactlyTheProviderRestControllers() throws Exception {
        JsonNode paths = specPaths("/v3/api-docs/" + OpenApiDocsConfig.PROVIDER_GROUP);

        assertEquals(new TreeSet<>(PROVIDER_REST_PATHS), pathNames(paths));
        assertEquals(PROVIDER_REST_OPERATIONS, operationCount(paths));
    }

    // Inversion test: without the global limit the ungrouped spec documents the
    // whole app (829 paths), so this fails if the limit is removed.
    @Test
    public void defaultSpecIsLimitedToTheProviderRestControllers() throws Exception {
        JsonNode paths = specPaths("/v3/api-docs");

        assertEquals(new TreeSet<>(PROVIDER_REST_PATHS), pathNames(paths));
        assertEquals(PROVIDER_REST_OPERATIONS, operationCount(paths));
    }

    @Test
    public void swaggerUiIsServed() throws Exception {
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    private JsonNode specPaths(String url) throws Exception {
        String body = mockMvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString();
        return objectMapper.readTree(body).path("paths");
    }

    private static Set<String> pathNames(JsonNode paths) {
        Set<String> names = new TreeSet<>();
        paths.fieldNames().forEachRemaining(names::add);
        return names;
    }

    private static int operationCount(JsonNode paths) {
        int count = 0;
        for (JsonNode path : paths) {
            for (String method : HTTP_METHODS) {
                if (path.has(method)) {
                    count++;
                }
            }
        }
        return count;
    }
}
