package org.openelisglobal.organization.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.address.service.OrganizationAddressService;
import org.openelisglobal.address.valueholder.AddressPart;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.organization.controller.OrganizationController;
import org.openelisglobal.organization.form.OrganizationForm;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.support.SimpleSessionStatus;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

public class OrganizationDuplicateExceptionTest {

    private Object originalFormFields;
    private Object originalMessageUtil;

    @Before
    public void setUp() {
        originalFormFields = ReflectionTestUtils.getField(FormFields.class, "instance");
        originalMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        FormFields formFields = mock(FormFields.class);
        when(formFields.useField(any(FormFields.Field.class))).thenReturn(false);
        when(formFields.useField(FormFields.Field.ADDRESS_COMMUNE)).thenReturn(true);
        when(formFields.useField(FormFields.Field.ADDRESS_VILLAGE)).thenReturn(true);
        ReflectionTestUtils.setField(FormFields.class, "instance", formFields);

        ReloadableResourceBundleMessageSource messageSource = new ReloadableResourceBundleMessageSource();
        messageSource.setBasename("classpath:languages/message");
        messageSource.setDefaultEncoding("UTF-8");
        messageSource.setUseCodeAsDefaultMessage(true);
        MessageUtil.setMessageSource(messageSource);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(FormFields.class, "instance", originalFormFields);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", originalMessageUtil);
    }

    @Test
    public void restController_directDuplicateOnInsert_returnsConflict() throws Exception {
        OrganizationService orgService = mock(OrganizationService.class);
        when(orgService.insert(any(Organization.class)))
                .thenThrow(new LIMSDuplicateRecordException("Duplicate record exists for Clinic A"));

        OrganizationRestController controller = createRestController(orgService);
        OrganizationForm form = newOrgForm("0", "Clinic A");
        BindingResult bindingResult = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<Object> response = controller.showUpdateOrganization(form, bindingResult);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("Duplicate record error.", response.getBody());
        assertTrue(bindingResult.hasGlobalErrors());
        assertEquals("errors.DuplicateRecord.activeonly", bindingResult.getGlobalError().getCode());
    }

    @Test
    public void restController_directDuplicateOnUpdate_returnsConflict() throws Exception {
        OrganizationService orgService = mock(OrganizationService.class);
        Organization existing = new Organization();
        existing.setId("42");
        existing.setOrganizationName("Clinic A");
        when(orgService.get("42")).thenReturn(existing);
        when(orgService.update(any(Organization.class)))
                .thenThrow(new LIMSDuplicateRecordException("Duplicate record exists for Clinic B"));

        OrganizationRestController controller = createRestController(orgService);
        OrganizationForm form = newOrgForm("42", "Clinic B");
        BindingResult bindingResult = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<Object> response = controller.showUpdateOrganization(form, bindingResult);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("Duplicate record error.", response.getBody());
        assertTrue(bindingResult.hasGlobalErrors());
        assertEquals("errors.DuplicateRecord.activeonly", bindingResult.getGlobalError().getCode());
    }

    @Test
    public void restController_wrappedDuplicateOnInsert_returnsConflict() throws Exception {
        OrganizationService orgService = mock(OrganizationService.class);
        when(orgService.insert(any(Organization.class))).thenThrow(
                new LIMSRuntimeException("wrapped", new LIMSDuplicateRecordException("Duplicate record exists")));

        OrganizationRestController controller = createRestController(orgService);
        OrganizationForm form = newOrgForm("0", "Clinic A");
        BindingResult bindingResult = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<Object> response = controller.showUpdateOrganization(form, bindingResult);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("Duplicate record error.", response.getBody());
        assertEquals("errors.DuplicateRecord.activeonly", bindingResult.getGlobalError().getCode());
    }

    @Test
    public void mvcController_directDuplicateOnInsert_rejectsDuplicateError() throws Exception {
        OrganizationService orgService = mock(OrganizationService.class);
        when(orgService.insert(any(Organization.class)))
                .thenThrow(new LIMSDuplicateRecordException("Duplicate record exists for Clinic A"));

        OrganizationController controller = createMvcController(orgService);
        OrganizationForm form = newOrgForm("0", "Clinic A");
        BindingResult bindingResult = new BeanPropertyBindingResult(form, "form");
        MockHttpServletRequest request = requestWithUser();
        ReflectionTestUtils.setField(controller, "request", request);

        assertNotNull(controller.showUpdateOrganization(request, form, bindingResult, new SimpleSessionStatus(),
                new RedirectAttributesModelMap()));
        assertTrue(bindingResult.hasGlobalErrors());
        assertEquals("errors.DuplicateRecord.activeonly", bindingResult.getGlobalError().getCode());
    }

    private OrganizationRestController createRestController(OrganizationService orgService) {
        OrganizationRestController controller = new OrganizationRestController(mockAddressPartService());
        OrganizationAddressService addressService = mock(OrganizationAddressService.class);
        when(addressService.getAddressPartsByOrganizationId(any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(controller, "organizationService", orgService);
        ReflectionTestUtils.setField(controller, "organizationAddressService", addressService);
        ReflectionTestUtils.setField(controller, "request", requestWithUser());
        return controller;
    }

    private OrganizationController createMvcController(OrganizationService orgService) {
        OrganizationController controller = new OrganizationController(mockAddressPartService());
        OrganizationAddressService addressService = mock(OrganizationAddressService.class);
        when(addressService.getAddressPartsByOrganizationId(any())).thenReturn(Collections.emptyList());
        ReflectionTestUtils.setField(controller, "organizationService", orgService);
        ReflectionTestUtils.setField(controller, "organizationAddressService", addressService);
        ReflectionTestUtils.setField(controller, "pageBuilderService", mock(PageBuilderService.class));
        return controller;
    }

    private static AddressPartService mockAddressPartService() {
        AddressPartService service = mock(AddressPartService.class);
        AddressPart dept = new AddressPart();
        dept.setId("1");
        dept.setPartName("department");
        AddressPart commune = new AddressPart();
        commune.setId("2");
        commune.setPartName("commune");
        AddressPart village = new AddressPart();
        village.setId("3");
        village.setPartName("village");
        when(service.getAll()).thenReturn(Arrays.asList(dept, commune, village));
        return service;
    }

    private static OrganizationForm newOrgForm(String id, String name) {
        OrganizationForm form = new OrganizationForm();
        form.setId(id);
        form.setOrganizationName(name);
        form.setIsActive("Y");
        return form;
    }

    private static MockHttpServletRequest requestWithUser() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        request.getSession(true).setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return request;
    }
}
