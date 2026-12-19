package org.openelisglobal.config;

import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.annotation.PreDestroy;
import org.junit.Test;
import org.openelisglobal.AppTestConfig;
import org.openelisglobal.BaseTestConfig;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.IsolatedDatabase;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Property missing (test common.properties default): nothing from springdoc is
 * loaded.
 */
// Register the class explicitly so the property gate itself is what keeps it out.
@ContextConfiguration(inheritLocations = false, classes = { AppTestConfig.class,
        OpenApiDocsConfigDisabledTest.TestConfig.class, OpenApiDocsConfig.class })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@IsolatedDatabase
public class OpenApiDocsConfigDisabledTest extends BaseWebContextSensitiveTest {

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

    @Test
    public void noSpringdocBeansWhenPropertyMissing() {
        assertTrue(webApplicationContext.getBeansOfType(OpenApiDocsConfig.class).isEmpty());
        assertTrue(webApplicationContext.getBeansOfType(GroupedOpenApi.class).isEmpty());
    }

    @Test
    public void apiDocsNotServedWhenPropertyMissing() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
    }
}