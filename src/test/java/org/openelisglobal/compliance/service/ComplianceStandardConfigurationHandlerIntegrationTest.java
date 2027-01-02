package org.openelisglobal.compliance.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.compliance.valueholder.ComplianceStandard;
import org.openelisglobal.compliance.valueholder.ComplianceStandard.ComplianceStandardStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

public class ComplianceStandardConfigurationHandlerIntegrationTest extends BaseWebContextSensitiveTest {

    private static final String NAME = "ITCS Drinking water";
    private static final String NUMBER = "ITCS-1";

    @Autowired
    private ComplianceStandardConfigurationHandler handler;

    @Autowired
    private ComplianceStandardService standardService;

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @Before
    public void setUp() throws Exception {
        jdbc = new JdbcTemplate(dataSource);
        cleanup();
        load("name,regulationNumber,issuingBody,version,effectiveDate,countryRegion,applicableSampleTypes,description,status\n"
                + NAME + "," + NUMBER + ",Ministry,1,2026-01-01,PNG,Water,Seeded text,ACTIVE\n");
    }

    @After
    public void tearDown() {
        cleanup();
    }

    @Test
    public void reloadingTheSeedKeepsItPreSeededAndKeepsEditsToColumnsTheFileLeavesOut() throws Exception {
        ComplianceStandard edited = standardService.getByRegulationNumberAndName(NUMBER, NAME);
        edited.setDescription("Edited by the admin");
        edited.setStatus(ComplianceStandardStatus.ARCHIVED);
        edited.setSysUserId("1");
        standardService.update(edited);

        load("name,regulationNumber,issuingBody\n" + NAME + "," + NUMBER + ",National Ministry\n");

        ComplianceStandard reloaded = standardService.getByRegulationNumberAndName(NUMBER, NAME);
        assertTrue(reloaded.getIsPreSeeded());
        assertEquals("National Ministry", reloaded.getIssuingBody());
        assertEquals("Edited by the admin", reloaded.getDescription());
        assertEquals(ComplianceStandardStatus.ARCHIVED, reloaded.getStatus());
        assertEquals("1", reloaded.getVersion());
        assertEquals("PNG", reloaded.getCountryRegion());
    }

    @Test
    public void aSeedRowCannotLowerIsPreSeeded() throws Exception {
        load("name,regulationNumber,isPreSeeded\n" + NAME + "," + NUMBER + ",false\n");

        assertTrue(standardService.getByRegulationNumberAndName(NUMBER, NAME).getIsPreSeeded());
    }

    private void load(String csv) throws Exception {
        handler.processConfiguration(new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)),
                "itcs-standards.csv");
    }

    private void cleanup() {
        jdbc.update("DELETE FROM clinlims.compliance_standard WHERE regulation_number LIKE 'ITCS-%'");
    }
}
