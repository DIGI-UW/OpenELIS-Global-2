
package org.openelisglobal.address;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.address.service.OrganizationAddressService;
import org.openelisglobal.address.valueholder.AddressPK;
import org.openelisglobal.address.valueholder.OrganizationAddress;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/*
 * this test class depends on the preloaded dummy data from the database for both AddressPart and Organisation
 * check; schema:Clinlims User:Clinlims Password: Clinlims table:address_part
 * check; schema:Clinlims User:Clinlims Password: Clinlims table:organisation
 */
@Transactional
public class OrganizationAddressServiceTest extends BaseWebContextSensitiveTest {

    @Autowired
    OrganizationAddressService addressService;

    @Autowired
    OrganizationService orgService;

    @Autowired
    private DataSource dataSource;

    @PersistenceContext
    private EntityManager entityManager;

    @Before
    public void init() throws Exception {
        executeDataSetWithStateManagement("testdata/organization-address.xml");
    }

    @Test
    public void createOrganizationAddress_shouldCreateOrganisationAddress() throws Exception {

        Organization organization = new Organization();
        organization.setOrganizationName("MTN");
        organization.setIsActive("Y");
        organization.setMlsSentinelLabFlag("Y");
        String orgId = orgService.insert(organization);

        OrganizationAddress address = new OrganizationAddress();
        address.setAddressPartId("6");
        address.setOrganizationId(orgId);
        address.setType("v");
        address.setValue("Lumumba Street");

        Assert.assertEquals(3, addressService.getAll().size());

        addressService.save(address);

        Assert.assertEquals(4, addressService.getAll().size());
    }

    @Test
    public void getAddressPartsByOrganizationId_shouldReturnAddressPartsByOrganizationId() throws Exception {
        List<OrganizationAddress> orgAddresses = addressService.getAddressPartsByOrganizationId("1000");

        Assert.assertEquals(2, orgAddresses.size());
        Assert.assertEquals("The first element should be Amore", orgAddresses.get(0).getValue(), "Amore");
        Assert.assertEquals("The first element should be 12345678", orgAddresses.get(1).getValue(), "12345678");
    }

    @Test
    public void save_ShouldPersistTheCompositeKeyColumnsAndReloadByKey() {
        Organization organization = new Organization();
        organization.setOrganizationName("Composite Key Lab");
        organization.setIsActive("Y");
        organization.setMlsSentinelLabFlag("N");
        String orgId = orgService.insert(organization);

        OrganizationAddress address = new OrganizationAddress();
        address.setOrganizationId(orgId);
        address.setAddressPartId("6");
        address.setType("v");
        address.setValue("Kampala Road");
        addressService.save(address);
        entityManager.flush();
        entityManager.clear();

        AddressPK key = new AddressPK();
        key.setTargetId(orgId);
        key.setAddressPartId("6");
        OrganizationAddress reloaded = addressService.get(key);
        Assert.assertEquals("Kampala Road", reloaded.getValue());
        Assert.assertEquals(orgId, reloaded.getOrganizationId());
        Assert.assertEquals("6", reloaded.getAddressPartId());
        Map<String, Object> row = new JdbcTemplate(dataSource)
                .queryForMap("SELECT value, type, last_updated FROM clinlims.organization_address"
                        + " WHERE organization_id = ? AND address_part_id = ?", Integer.parseInt(orgId), 6);
        Assert.assertEquals("Kampala Road", row.get("value"));
        Assert.assertEquals("v", row.get("type"));
        Assert.assertNotNull(row.get("last_updated"));
    }
}
