package org.openelisglobal.config;

import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.springdoc.core.models.GroupedOpenApi;
import org.springframework.test.context.ContextConfiguration;

/**
 * Property missing (test common.properties default): nothing from springdoc is
 * loaded.
 */
// Register the class explicitly so the property gate itself is what keeps it out.
@ContextConfiguration(classes = OpenApiDocsConfig.class)
public class OpenApiDocsConfigDisabledTest extends BaseWebContextSensitiveTest {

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