package org.openelisglobal.common.provider.query.rest;

import static org.mockito.Mockito.mock;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.Test;
import org.openelisglobal.panel.service.PanelService;
import org.openelisglobal.renamemethod.service.RenameMethodService;
import org.openelisglobal.renametestsection.service.RenameTestSectionService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.testconfiguration.service.ResultSelectListService;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.unitofmeasure.service.UnitOfMeasureService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebAppConfiguration
@ContextConfiguration(classes = { SliceSecurityConfig.class, EntityNamesProviderRestController.class,
        EntityNamesProviderRestControllerSecurityTest.TestConfig.class })
public class EntityNamesProviderRestControllerSecurityTest extends SecuritySliceMockMvcTest {

    @Test
    public void names_anonymousReturnsUnauthorized() throws Exception {
        mockMvc.perform(namesRequest()).andExpect(status().isUnauthorized());
    }

    @Test
    public void names_resultsReturnsForbidden() throws Exception {
        mockMvc.perform(namesRequest().with(user("results").roles("RESULTS"))).andExpect(status().isForbidden());
    }

    @Test
    public void names_adminReturnsNotFound() throws Exception {
        mockMvc.perform(namesRequest().with(user("admin").roles("ADMIN"))).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("invalid"));
    }

    private static MockHttpServletRequestBuilder namesRequest() {
        return get("/rest/EntityNamesProvider").param("entityId", "1").param("entityName", "resultSelectOption");
    }

    @Configuration
    static class TestConfig {
        @Bean
        PanelService panelService() {
            return mock(PanelService.class);
        }

        @Bean
        RenameMethodService renameMethodService() {
            return mock(RenameMethodService.class);
        }

        @Bean
        RenameTestSectionService renameTestSectionService() {
            return mock(RenameTestSectionService.class);
        }

        @Bean
        ResultSelectListService resultSelectListService() {
            return mock(ResultSelectListService.class);
        }

        @Bean
        TypeOfSampleService typeOfSampleService() {
            return mock(TypeOfSampleService.class);
        }

        @Bean
        UnitOfMeasureService unitOfMeasureService() {
            return mock(UnitOfMeasureService.class);
        }
    }
}
