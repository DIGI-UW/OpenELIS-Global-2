package org.openelisglobal.reports.vectorsurveillance;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.annotation.PreDestroy;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.AppTestConfig;
import org.openelisglobal.BaseTestConfig;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.IsolatedDatabase;
import org.openelisglobal.interceptor.ModuleAuthenticationInterceptor;
import org.openelisglobal.testsupport.SliceSecurityConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.testcontainers.containers.PostgreSQLContainer;

@Transactional
@ContextConfiguration(inheritLocations = false, classes = { AppTestConfig.class,
        VectorSurveillanceRestControllerIntegrationTest.TestConfig.class })
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@IsolatedDatabase
public class VectorSurveillanceRestControllerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String INDICES = "/rest/reports/vector-surveillance/indices";

    /**
     * Adds the module interceptor to the test context. The context starts against
     * its own freshly seeded database.
     */
    @Configuration
    @Import({ SliceSecurityConfig.class, ModuleAuthenticationInterceptor.class })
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

        @Bean
        MappedInterceptor vectorModuleInterceptor(ModuleAuthenticationInterceptor interceptor) {
            return new MappedInterceptor(new String[] { "/rest/reports/vector-surveillance/**",
                    "/rest/admin/vector/manual-entry-fields/**" }, interceptor);
        }
    }

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
    }

    @Test
    public void indicesReturnTheSeededSiteAggregates() throws Exception {
        executeDataSetWithStateManagement("testdata/vector-surveillance-positivity.xml");
        jdbcTemplate.update("INSERT INTO clinlims.test_result"
                + " (id, test_id, tst_rslt_type, value, significance, is_active, sort_order, lastupdated) VALUES"
                + " (9001, 900, 'D', 'POSITIVE', 'POSITIVE', true, 1, now()),"
                + " (9002, 900, 'D', 'NEGATIVE', 'NEGATIVE', true, 2, now())");
        jdbcTemplate.update("INSERT INTO clinlims.analysis"
                + " (id, vector_pool_id, test_id, test_sect_id, revision, status_id, status, started_date, entry_date,"
                + " analysis_type, reflex_trigger, referred_out, corrected, result_calculated, type_of_sample_name,"
                + " fhir_uuid, lastupdated)"
                + " SELECT analysis_id, pool_id, 900, 900, 1, 900, '1', now(), now(), 'MANUAL', false, false,"
                + " false, false, 'Mosquito', gen_random_uuid(), now() FROM (VALUES (9100, 900), (9101, 901))"
                + " AS pools(analysis_id, pool_id)");
        jdbcTemplate.update("INSERT INTO clinlims.result"
                + " (id, analysis_id, analyte_id, test_result_id, sort_order, result_type, value, grouping,"
                + " fhir_uuid, lastupdated) VALUES"
                + " (9100, 9100, 900, 9002, 1, 'D', 'NEGATIVE', 0, gen_random_uuid(), now()),"
                + " (9101, 9101, 900, 9001, 1, 'D', 'POSITIVE', 0, gen_random_uuid(), now())");

        mockMvc.perform(get(INDICES).with(user("vector-results").roles("RESULTS")).param("dateFrom", "2026-07-06")
                .param("dateTo", "2026-07-06").param("siteId", "900")).andExpect(status().isOk())
                .andExpect(jsonPath("$.collectionDensity.length()").value(1))
                .andExpect(jsonPath("$.collectionDensity[0].periodLabel").value("2026-W28"))
                .andExpect(jsonPath("$.collectionDensity[0].siteId").value(900))
                .andExpect(jsonPath("$.collectionDensity[0].siteName").value("Site A North"))
                .andExpect(jsonPath("$.collectionDensity[0].poolCount").value(3))
                .andExpect(jsonPath("$.collectionDensity[0].specimenCount").value(28))
                .andExpect(jsonPath("$.speciesDistribution.length()").value(1))
                .andExpect(jsonPath("$.speciesDistribution[0].speciesId").value(900))
                .andExpect(jsonPath("$.speciesDistribution[0].genus").value("Anopheles"))
                .andExpect(jsonPath("$.speciesDistribution[0].species").value("gambiae"))
                .andExpect(jsonPath("$.speciesDistribution[0].specimenCount").value(29))
                .andExpect(jsonPath("$.pathogenPositivity.length()").value(1))
                .andExpect(jsonPath("$.pathogenPositivity[0].pathogen").value("Malaria Parasite Detection"))
                .andExpect(jsonPath("$.pathogenPositivity[0].poolsPositive").value(1))
                .andExpect(jsonPath("$.pathogenPositivity[0].poolsTested").value(2))
                .andExpect(jsonPath("$.pathogenPositivity[0].positivityPct").value(50.0))
                .andExpect(jsonPath("$.positivityConfigured").value(true))
                .andExpect(jsonPath("$.sitesWithPositives").value(1));
    }

    @Test
    public void indicesDenyAnUnauthorizedRoleBeforeParsingDates() throws Exception {
        // Liquibase maps VectorSurveillanceDashboard to the page. The REST route uses
        // @PreAuthorize.
        mockMvc.perform(get(INDICES).with(user("vector-reception").roles("RECEPTION")).param("dateFrom", "invalid"))
                .andExpect(status().isForbidden());
    }
}
