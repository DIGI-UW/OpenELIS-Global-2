package org.openelisglobal.sample.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.sample.action.util.SampleUtil;
import org.openelisglobal.sample.form.SampleEditForm;
import org.openelisglobal.sample.service.SampleEditService;
import org.openelisglobal.sample.service.SampleEditServiceImpl;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.validator.SampleEditFormValidator;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.Errors;

public class SampleEditValidationAndConcurrencyTest {

    private Object originalFactory;
    private Object originalMessageUtil;

    @Before
    public void setUp() {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        IStatusService statusService = mock(IStatusService.class);
        when(statusService.getStatusID(any(org.openelisglobal.common.services.StatusService.AnalysisStatus.class)))
                .thenReturn("1");
        when(statusService.getStatusID(any(org.openelisglobal.common.services.StatusService.SampleStatus.class)))
                .thenReturn("2");
        doReturn(statusService).when(factory).getBean(IStatusService.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        doReturn(configProps).when(factory).getBean(DefaultConfigurationProperties.class);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        MessageUtil.setMessageSource(new StaticMessageSource());
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", originalMessageUtil);
    }

    @Test
    public void saveSampleEdit_returnsBadRequestAndSkipsPersistenceWhenNewAccessionNumberIsInvalid() throws Exception {
        SampleEditRestController controller = new SampleEditRestController();
        SampleService sampleService = mock(SampleService.class);
        SampleEditFormValidator formValidator = mock(SampleEditFormValidator.class);
        SampleUtil sampleUtil = mock(SampleUtil.class);
        SampleEditService sampleEditService = mock(SampleEditService.class);
        FhirTransformService fhirTransformService = mock(FhirTransformService.class);

        ReflectionTestUtils.setField(controller, "sampleService", sampleService);
        ReflectionTestUtils.setField(controller, "formValidator", formValidator);
        ReflectionTestUtils.setField(controller, "sampleUtil", sampleUtil);
        ReflectionTestUtils.setField(controller, "sampleEditService", sampleEditService);
        ReflectionTestUtils.setField(controller, "fhirTransformService", fhirTransformService);

        SampleEditForm form = new SampleEditForm();
        form.setAccessionNumber("OLD-100");
        form.setNewAccessionNumber("DUP-200");

        when(sampleService.getSampleByAccessionNumber("OLD-100")).thenReturn(null);
        when(sampleUtil.accessionNumberChanged(form)).thenReturn(true);
        doAnswer(invocation -> {
            Errors errors = invocation.getArgument(1);
            errors.rejectValue("newAccessionNumber", "sample.entry.invalid.accession.number.used",
                    "Accession number already in use");
            return null;
        }).when(sampleUtil).validateNewAccessionNumber(eq("DUP-200"), any(Errors.class));

        MockHttpServletRequest request = requestWithUser("1");
        ReflectionTestUtils.setField(controller, "request", request);
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<?> response = controller.saveSampleEdit(request, form, bindingResult);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        verify(sampleUtil, never()).updateAccessionNumberInSample(any(), any());
        verify(sampleEditService, never()).editSample(any(), any(), any(), anyBoolean(), any());
        verify(fhirTransformService, never()).transformAnalysisByIds(any());
    }

    @Test
    public void saveSampleEdit_clearsUpdatedAnalysisListAfterFhirSync() throws Exception {
        SampleEditRestController controller = new SampleEditRestController();
        SampleService sampleService = mock(SampleService.class);
        SampleEditFormValidator formValidator = mock(SampleEditFormValidator.class);
        SampleUtil sampleUtil = mock(SampleUtil.class);
        SampleEditService sampleEditService = mock(SampleEditService.class);
        FhirTransformService fhirTransformService = mock(FhirTransformService.class);

        ReflectionTestUtils.setField(controller, "sampleService", sampleService);
        ReflectionTestUtils.setField(controller, "formValidator", formValidator);
        ReflectionTestUtils.setField(controller, "sampleUtil", sampleUtil);
        ReflectionTestUtils.setField(controller, "sampleEditService", sampleEditService);
        ReflectionTestUtils.setField(controller, "fhirTransformService", fhirTransformService);

        SampleEditForm form = new SampleEditForm();
        form.setAccessionNumber("ACC-300");

        when(sampleService.getSampleByAccessionNumber("ACC-300")).thenReturn(null);
        when(sampleUtil.accessionNumberChanged(form)).thenReturn(false);
        List<String> updatedIds = Arrays.asList("11", "12");
        when(sampleEditService.getUpdatedAnalysisList()).thenReturn(updatedIds);

        MockHttpServletRequest request = requestWithUser("1");
        ReflectionTestUtils.setField(controller, "request", request);
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<?> response = controller.saveSampleEdit(request, form, bindingResult);

        assertEquals(HttpStatus.OK, response.getStatusCode());
        verify(fhirTransformService).transformAnalysisByIds(updatedIds);
        verify(sampleEditService).clearUpdatedAnalysisList();
    }

    @Test
    @SuppressWarnings("unchecked")
    public void sampleEditServiceImpl_isolatesUpdatedAnalysisListPerThread() throws Exception {
        SampleEditServiceImpl service = new SampleEditServiceImpl();
        ThreadLocal<List<String>> threadLocal = (ThreadLocal<List<String>>) ReflectionTestUtils.getField(service,
                "updatedAnalysisList");

        CountDownLatch bothSet = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<List<String>> f1 = executor.submit(() -> {
                threadLocal.set(Collections.singletonList("A-1"));
                bothSet.countDown();
                release.await(5, TimeUnit.SECONDS);
                List<String> seen = service.getUpdatedAnalysisList();
                service.clearUpdatedAnalysisList();
                assertTrue(service.getUpdatedAnalysisList().isEmpty());
                return seen;
            });
            Future<List<String>> f2 = executor.submit(() -> {
                threadLocal.set(Collections.singletonList("B-2"));
                bothSet.countDown();
                release.await(5, TimeUnit.SECONDS);
                List<String> seen = service.getUpdatedAnalysisList();
                service.clearUpdatedAnalysisList();
                assertTrue(service.getUpdatedAnalysisList().isEmpty());
                return seen;
            });

            assertTrue(bothSet.await(5, TimeUnit.SECONDS));
            release.countDown();

            assertEquals(Collections.singletonList("A-1"), f1.get(5, TimeUnit.SECONDS));
            assertEquals(Collections.singletonList("B-2"), f2.get(5, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    private MockHttpServletRequest requestWithUser(String userId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(Integer.parseInt(userId));
        request.getSession().setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return request;
    }
}
