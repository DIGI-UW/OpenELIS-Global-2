package org.openelisglobal.fhir.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import javax.sql.DataSource;
import org.hl7.fhir.r4.model.Extension;
import org.hl7.fhir.r4.model.Location;
import org.hl7.fhir.r4.model.Reference;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.organization.service.OrganizationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * OGC-1753: FHIR R4 gives {@code Organization.partOf} to the geographic parent
 * and {@code Location.partOf} to physical containment, so the supervising
 * facility travels in an OpenELIS extension on both, referencing the
 * supervisor's Organization.
 */
public class OrganizationTransformSupervisingFacilityTest extends BaseWebContextSensitiveTest {

    @Autowired
    private OrganizationTransformService transformService;
    @Autowired
    private OrganizationService organizationService;
    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;

    @Before
    @Override
    public void setUp() throws Exception {
        super.setUp();
        executeDataSetWithStateManagement("testdata/organization.xml");
        jdbc = new JdbcTemplate(dataSource);
    }

    @Test
    public void aSupervisedFacilityCarriesItsSupervisorInAnExtension_onTheOrganizationAndTheLocation() {
        jdbc.update("UPDATE clinlims.organization SET supervising_org_id = 3 WHERE id = 4");

        org.hl7.fhir.r4.model.Organization organization = transformService
                .transformToFhirOrganization(organizationService.get("4"));
        Extension onOrganization = organization
                .getExtensionByUrl(OrganizationTransformService.SUPERVISING_FACILITY_EXTENSION);
        assertEquals("Organization/f2cdeff8-8d5b-4023-bd7c-932b4b98b6d3",
                ((Reference) onOrganization.getValue()).getReference());
        assertEquals("Global Health Org", ((Reference) onOrganization.getValue()).getDisplay());

        Location location = transformService.transformToFhirLocation(organizationService.get("4"));
        Extension onLocation = location.getExtensionByUrl(OrganizationTransformService.SUPERVISING_FACILITY_EXTENSION);
        assertEquals("Organization/f2cdeff8-8d5b-4023-bd7c-932b4b98b6d3",
                ((Reference) onLocation.getValue()).getReference());
        assertEquals("partOf is left to physical containment", false, location.hasPartOf());
    }

    @Test
    public void aFacilityWithoutASupervisor_hasNoExtension() {
        assertNull(transformService.transformToFhirOrganization(organizationService.get("4"))
                .getExtensionByUrl(OrganizationTransformService.SUPERVISING_FACILITY_EXTENSION));
        assertNull(transformService.transformToFhirLocation(organizationService.get("4"))
                .getExtensionByUrl(OrganizationTransformService.SUPERVISING_FACILITY_EXTENSION));
    }
}
