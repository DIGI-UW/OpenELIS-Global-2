package org.openelisglobal.organization.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.address.service.OrganizationAddressService;
import org.openelisglobal.address.valueholder.AddressPart;
import org.openelisglobal.address.valueholder.OrganizationAddress;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.organization.controller.OrganizationController;
import org.openelisglobal.organization.form.OrganizationForm;
import org.openelisglobal.organization.valueholder.Organization;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;

public class OrganizationAddressPartsPersistenceTest {

    private Object originalFormFields;
    private Object origRestDept;
    private Object origRestCommune;
    private Object origRestVillage;
    private Object origMvcDept;
    private Object origMvcCommune;
    private Object origMvcVillage;

    private OrganizationAddressService organizationAddressService;
    private OrganizationRestController restController;
    private OrganizationController mvcController;

    @Before
    public void setUp() {
        originalFormFields = ReflectionTestUtils.getField(FormFields.class, "instance");
        FormFields formFields = mock(FormFields.class);
        when(formFields.useField(any(FormFields.Field.class))).thenReturn(true);
        ReflectionTestUtils.setField(FormFields.class, "instance", formFields);

        AddressPartService addressPartService = mock(AddressPartService.class);
        when(addressPartService.getAll())
                .thenReturn(List.of(part("1", "department"), part("2", "commune"), part("3", "village")));

        restController = new OrganizationRestController(addressPartService);
        mvcController = new OrganizationController(addressPartService);

        origRestDept = ReflectionTestUtils.getField(OrganizationRestController.class, "useDepartment");
        origRestCommune = ReflectionTestUtils.getField(OrganizationRestController.class, "useCommune");
        origRestVillage = ReflectionTestUtils.getField(OrganizationRestController.class, "useVillage");
        origMvcDept = ReflectionTestUtils.getField(OrganizationController.class, "useDepartment");
        origMvcCommune = ReflectionTestUtils.getField(OrganizationController.class, "useCommune");
        origMvcVillage = ReflectionTestUtils.getField(OrganizationController.class, "useVillage");

        ReflectionTestUtils.setField(OrganizationRestController.class, "useDepartment", true);
        ReflectionTestUtils.setField(OrganizationRestController.class, "useCommune", true);
        ReflectionTestUtils.setField(OrganizationRestController.class, "useVillage", true);
        ReflectionTestUtils.setField(OrganizationController.class, "useDepartment", true);
        ReflectionTestUtils.setField(OrganizationController.class, "useCommune", true);
        ReflectionTestUtils.setField(OrganizationController.class, "useVillage", true);

        organizationAddressService = mock(OrganizationAddressService.class);
        MockHttpServletRequest request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(5);
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        request.setSession(session);

        ReflectionTestUtils.setField(restController, "organizationAddressService", organizationAddressService);
        ReflectionTestUtils.setField(restController, "request", request);
        ReflectionTestUtils.setField(mvcController, "organizationAddressService", organizationAddressService);
        ReflectionTestUtils.setField(mvcController, "request", request);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(OrganizationRestController.class, "useDepartment", origRestDept);
        ReflectionTestUtils.setField(OrganizationRestController.class, "useCommune", origRestCommune);
        ReflectionTestUtils.setField(OrganizationRestController.class, "useVillage", origRestVillage);
        ReflectionTestUtils.setField(OrganizationController.class, "useDepartment", origMvcDept);
        ReflectionTestUtils.setField(OrganizationController.class, "useCommune", origMvcCommune);
        ReflectionTestUtils.setField(OrganizationController.class, "useVillage", origMvcVillage);
        ReflectionTestUtils.setField(FormFields.class, "instance", originalFormFields);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void restController_createsAndPersistsDepartmentCommuneAndVillageWithInsertedOrgId() {
        OrganizationForm form = new OrganizationForm();
        form.setId("0");
        form.setDepartment("West");
        form.setCommune("Petion-Ville");
        form.setVillage("Kenscoff");

        Map<String, OrganizationAddress> parts = ReflectionTestUtils.invokeMethod(restController, "createAddressParts",
                form, true);

        assertEquals(3, parts.size());
        assertEquals("West", parts.get("department").getValue());
        assertEquals("Petion-Ville", parts.get("commune").getValue());
        assertEquals("Kenscoff", parts.get("village").getValue());

        Organization insertedOrg = new Organization();
        insertedOrg.setId("42");
        ReflectionTestUtils.invokeMethod(restController, "persistAddressParts", insertedOrg, parts);

        ArgumentCaptor<OrganizationAddress> captor = ArgumentCaptor.forClass(OrganizationAddress.class);
        verify(organizationAddressService, times(3)).save(captor.capture());
        for (OrganizationAddress saved : captor.getAllValues()) {
            assertEquals("42", saved.getOrganizationId());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void restController_skipsBlankNewAddressPartsButRetainsExistingPartsWhenCleared() {
        OrganizationAddress existingCommune = new OrganizationAddress();
        existingCommune.setOrganizationId("42");
        existingCommune.setAddressPartId("2");
        existingCommune.setValue("Old Commune");
        when(organizationAddressService.getAddressPartsByOrganizationId("42")).thenReturn(List.of(existingCommune));

        OrganizationForm form = new OrganizationForm();
        form.setId("42");
        form.setDepartment(null);
        form.setCommune("");
        form.setVillage("   ");

        Map<String, OrganizationAddress> parts = ReflectionTestUtils.invokeMethod(restController, "createAddressParts",
                form, false);

        assertFalse(parts.containsKey("department"));
        assertTrue(parts.containsKey("commune"));
        assertEquals("", parts.get("commune").getValue());
        assertFalse(parts.containsKey("village"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void mvcController_createsAndPersistsCommuneAndVillageWithInsertedOrgId() {
        OrganizationForm form = new OrganizationForm();
        form.setId("0");
        form.setCommune("Delmas");
        form.setVillage("Tabarre");

        Map<String, OrganizationAddress> parts = ReflectionTestUtils.invokeMethod(mvcController, "createAddressParts",
                form, true);

        assertEquals(2, parts.size());
        assertEquals("Delmas", parts.get("commune").getValue());
        assertEquals("Tabarre", parts.get("village").getValue());

        Organization insertedOrg = new Organization();
        insertedOrg.setId("77");
        ReflectionTestUtils.invokeMethod(mvcController, "persistAddressParts", insertedOrg, parts);

        ArgumentCaptor<OrganizationAddress> captor = ArgumentCaptor.forClass(OrganizationAddress.class);
        verify(organizationAddressService, times(2)).save(captor.capture());
        for (OrganizationAddress saved : captor.getAllValues()) {
            assertEquals("77", saved.getOrganizationId());
        }
    }

    private AddressPart part(String id, String name) {
        AddressPart part = new AddressPart();
        part.setId(id);
        part.setPartName(name);
        return part;
    }
}
