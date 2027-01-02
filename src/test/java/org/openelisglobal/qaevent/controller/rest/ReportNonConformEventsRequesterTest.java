package org.openelisglobal.qaevent.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.RequesterService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.organization.valueholder.Organization;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.qaevent.form.NonConformingEventForm;
import org.openelisglobal.qaevent.service.NceAttachmentService;
import org.openelisglobal.qaevent.service.NceCategoryService;
import org.openelisglobal.qaevent.service.NceNumberGeneratorService;
import org.openelisglobal.qaevent.service.NceReportService;
import org.openelisglobal.requester.valueholder.SampleRequester;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.search.service.SearchResultsService;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Runs on the real Spring context: {@link RequesterService} resolves its
 * services and requester type ids in a static block the first time the class is
 * loaded, so creating one (or a Mockito mock of it) under a mocked
 * {@link org.openelisglobal.spring.util.SpringContext} would leave mocks in
 * those statics for every later test in the fork.
 */
public class ReportNonConformEventsRequesterTest extends BaseWebContextSensitiveTest {

    @Test
    public void requesterService_setSampleId_clearsCachedRequesterState() {
        RequesterService requester = new RequesterService("100");
        ReflectionTestUtils.setField(requester, "person", new Person());
        ReflectionTestUtils.setField(requester, "requestorPerson", new Person());
        ReflectionTestUtils.setField(requester, "requesters", Collections.singletonList(new SampleRequester()));
        ReflectionTestUtils.setField(requester, "organization", new Organization());
        ReflectionTestUtils.setField(requester, "organizationDepartment", new Organization());

        requester.setSampleId("200");

        assertNull(ReflectionTestUtils.getField(requester, "person"));
        assertNull(ReflectionTestUtils.getField(requester, "requestorPerson"));
        assertNull(ReflectionTestUtils.getField(requester, "requesters"));
        assertNull(ReflectionTestUtils.getField(requester, "organization"));
        assertNull(ReflectionTestUtils.getField(requester, "organizationDepartment"));
    }

    @Test
    public void getReportNonConformingEvent_resolvesFreshRequesterPerSampleAndHandlesMissingSpecimenId() {
        SampleService sampleService = mock(SampleService.class);
        SampleItemService sampleItemService = mock(SampleItemService.class);
        NceCategoryService nceCategoryService = mock(NceCategoryService.class);
        NceNumberGeneratorService nceNumberGeneratorService = mock(NceNumberGeneratorService.class);
        SystemUserService systemUserService = mock(SystemUserService.class);

        Sample sampleA = new Sample();
        sampleA.setId("10");
        Sample sampleB = new Sample();
        sampleB.setId("20");
        when(sampleService.getSampleByAccessionNumber("ACC-A")).thenReturn(sampleA);
        when(sampleService.getSampleByAccessionNumber("ACC-B")).thenReturn(sampleB);
        when(nceCategoryService.getActiveCategoriesAsIdValuePairs()).thenReturn(Collections.emptyList());
        when(nceNumberGeneratorService.generateNceNumber()).thenReturn("NCE-1", "NCE-2");

        SystemUser user = new SystemUser();
        user.setFirstName("Lab");
        user.setLastName("Tech");
        when(systemUserService.getUserById("1")).thenReturn(user);

        RequesterService requesterA = mock(RequesterService.class);
        when(requesterA.getReferringSiteName()).thenReturn("Clinic Alpha");
        when(requesterA.getRequesterLastFirstName()).thenReturn("Smith, Alice");

        RequesterService requesterB = mock(RequesterService.class);
        when(requesterB.getReferringSiteName()).thenReturn("Clinic Beta");
        when(requesterB.getRequesterLastFirstName()).thenReturn("Jones, Bob");

        ReportNonConformEventsRestController controller = new ReportNonConformEventsRestController(sampleService,
                sampleItemService, mock(SearchResultsService.class), mock(NceReportService.class), nceCategoryService,
                mock(NceAttachmentService.class), nceNumberGeneratorService) {
            @Override
            RequesterService createRequesterService(String sampleId) {
                return "10".equals(sampleId) ? requesterA : requesterB;
            }
        };
        ReflectionTestUtils.setField(controller, "systemUserService", systemUserService);

        MockHttpServletRequest request = authenticatedRequest();

        Map<String, String> paramsA = new HashMap<>();
        paramsA.put("labOrderNumber", "ACC-A");
        ResponseEntity<?> responseA = controller.getReportNonConformingEvent(paramsA, request);

        assertEquals(HttpStatus.OK, responseA.getStatusCode());
        NonConformingEventForm formA = (NonConformingEventForm) responseA.getBody();
        assertEquals("Clinic Alpha", formA.getSite());
        assertEquals("Smith, Alice", formA.getPrescriberName());

        Map<String, String> paramsB = new HashMap<>();
        paramsB.put("labOrderNumber", "ACC-B");
        ResponseEntity<?> responseB = controller.getReportNonConformingEvent(paramsB, request);

        assertEquals(HttpStatus.OK, responseB.getStatusCode());
        NonConformingEventForm formB = (NonConformingEventForm) responseB.getBody();
        assertEquals("Clinic Beta", formB.getSite());
        assertEquals("Jones, Bob", formB.getPrescriberName());

        verify(sampleItemService, never()).getData(any(String.class));
    }

    private MockHttpServletRequest authenticatedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        request.getSession().setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return request;
    }
}
