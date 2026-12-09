package org.openelisglobal.compliance.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.configuration.service.DomainConfigurationHandler;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;

/**
 * A compliance standards, parameter groups or thresholds file keeps its good
 * rows when the database refuses one row (FR-6-006). Each file used to run in
 * one transaction, so the refused row marked it rollback-only and the commit
 * dropped every row of the file (OGC-1751). Each file closes with the SUMMARY
 * line the other configuration loaders write.
 */
public class ComplianceConfigurationHandlerRowFailureTest extends BaseWebContextSensitiveTest {

    private static final String STANDARD = "TEST-001-2024,Test Standard";
    private static final String STANDARD_ID = "30001";
    private static final String GROUP_ID = "30001";

    @Autowired
    @Qualifier("complianceStandardConfigurationHandler")
    private DomainConfigurationHandler standardHandler;

    @Autowired
    @Qualifier("complianceParameterGroupConfigurationHandler")
    private DomainConfigurationHandler groupHandler;

    @Autowired
    @Qualifier("complianceThresholdConfigurationHandler")
    private DomainConfigurationHandler thresholdHandler;

    @Autowired
    private ComplianceStandardService complianceStandardService;

    @Autowired
    private ParameterGroupService parameterGroupService;

    @Autowired
    private ComplianceThresholdService complianceThresholdService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/compliance_standards.xml");
    }

    @Test
    public void aStandardRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        standardHandler.processConfiguration(
                csv("name,regulationNumber,issuingBody,version,effectiveDate,countryRegion,status\n" //
                        + "Row Failure Standard A,RF-1751-A,Body,1.0,2024-01-01,KE,DRAFT\n" //
                        + "Row Failure Standard B,RF-1751-B,Body," + "9".repeat(101) + ",2024-01-01,KE,DRAFT\n" //
                        + "Row Failure Standard C,RF-1751-C,Body,1.0,2024-01-01,KE,DRAFT\n"),
                "row-failure-standards.csv");

        assertNotNull(complianceStandardService.getByRegulationNumberAndName("RF-1751-A", "Row Failure Standard A"));
        assertNull(complianceStandardService.getByRegulationNumberAndName("RF-1751-B", "Row Failure Standard B"));
        assertNotNull(complianceStandardService.getByRegulationNumberAndName("RF-1751-C", "Row Failure Standard C"));
        assertEquals("SUMMARY file=row-failure-standards.csv domain=compliance-standards created=2 updated=0 skipped=1",
                standardHandler.getLastSummary().toLine());
    }

    @Test
    public void aParameterGroupRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        groupHandler.processConfiguration(csv("regulationNumber,standardName,name\n" //
                + STANDARD + ",Row Failure Group A\n" //
                + STANDARD + ",Row Failure Group " + "B".repeat(256) + "\n" //
                + STANDARD + ",Row Failure Group C\n"), "row-failure-parameter-groups.csv");

        assertTrue(groupExists("Row Failure Group A"));
        assertFalse(parameterGroupService.getGroupsByStandardId(STANDARD_ID).stream()
                .anyMatch(g -> g.getName().startsWith("Row Failure Group B")));
        assertTrue(groupExists("Row Failure Group C"));
        assertEquals(
                "SUMMARY file=row-failure-parameter-groups.csv domain=compliance-standards created=2 updated=0 skipped=1",
                groupHandler.getLastSummary().toLine());
    }

    @Test
    public void aThresholdRowTheDatabaseRefusesIsSkippedAndTheOtherRowsLoad() throws Exception {
        thresholdHandler.processConfiguration(
                csv("regulationNumber,standardName,groupName,parameterCode,displayName,thresholdType,maxValue,units\n" //
                        + STANDARD + ",Test Parameter Group,RF_A,Row Failure A,MAXIMUM,10,mg/L\n" //
                        + STANDARD + ",Test Parameter Group,RF_B,Row Failure B,MAXIMUM,10," + "u".repeat(51) + "\n" //
                        + STANDARD + ",Test Parameter Group,RF_C,Row Failure C,MAXIMUM,10,mg/L\n"),
                "row-failure-thresholds.csv");

        assertTrue(thresholdExists("RF_A"));
        assertFalse(thresholdExists("RF_B"));
        assertTrue(thresholdExists("RF_C"));
        assertEquals(
                "SUMMARY file=row-failure-thresholds.csv domain=compliance-standards created=2 updated=0 skipped=1",
                thresholdHandler.getLastSummary().toLine());
    }

    private boolean groupExists(String name) {
        return parameterGroupService.getGroupsByStandardId(STANDARD_ID).stream()
                .anyMatch(g -> name.equals(g.getName()));
    }

    private boolean thresholdExists(String parameterCode) {
        return complianceThresholdService.getThresholdsByGroupId(GROUP_ID).stream()
                .anyMatch(t -> parameterCode.equals(t.getParameterCode()));
    }

    private static ByteArrayInputStream csv(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }
}
