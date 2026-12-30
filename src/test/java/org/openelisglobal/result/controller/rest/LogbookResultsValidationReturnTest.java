package org.openelisglobal.result.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.formfields.FormFields;
import org.openelisglobal.common.paging.PagingBean;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.referral.service.ReferralTypeService;
import org.openelisglobal.result.action.util.ResultsPaging;
import org.openelisglobal.result.action.util.ResultsValidation;
import org.openelisglobal.result.form.LogbookResultsForm;
import org.openelisglobal.result.service.LogbookResultsPersistService;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;

public class LogbookResultsValidationReturnTest {

    private Object originalFactory;
    private Object originalFormFields;
    private Object originalMessages;
    private LogbookResultsRestController controller;
    private LogbookResultsPersistService persistService;

    @Before
    public void setUp() throws Exception {
        originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        originalFormFields = ReflectionTestUtils.getField(FormFields.class, "instance");
        originalMessages = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        DefaultConfigurationProperties configProps = mock(DefaultConfigurationProperties.class);
        when(configProps.getPropertyValue(any(ConfigurationProperties.Property.class))).thenReturn("");
        when(configProps.getPropertyValueUpperCase(any(ConfigurationProperties.Property.class))).thenReturn("");
        doReturn(configProps).when(factory).getBean(DefaultConfigurationProperties.class);
        doReturn(mock(ResultService.class)).when(factory).getBean(ResultService.class);
        ResultsValidation resultsValidation = mock(ResultsValidation.class);
        when(resultsValidation.validateModifiedItems(any())).thenAnswer(inv -> {
            List<TestResultItem> items = inv.getArgument(0);
            BeanPropertyBindingResult errors = new BeanPropertyBindingResult(items, "items");
            for (TestResultItem item : items) {
                if (item.isFailedValidation() || "INVALID".equals(item.getResultValue())) {
                    errors.reject("errors.followingAccession", new String[] { item.getAccessionNumber() },
                            "errors.followingAccession");
                    errors.reject("result.invalid", "Validation failed for " + item.getTestName());
                }
            }
            return errors;
        });
        doReturn(resultsValidation).when(factory).getBean(ResultsValidation.class);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        FormFields formFields = mock(FormFields.class);
        ReflectionTestUtils.setField(FormFields.class, "instance", formFields);

        StaticMessageSource messageSource = new StaticMessageSource();
        Locale locale = LocaleContextHolder.getLocale();
        messageSource.addMessage("errors.followingAccession", locale, "Errors for accession number {0} :");
        messageSource.addMessage("error.results.staleSave", locale,
                "This result was updated by another user since you loaded it.");
        MessageUtil.setMessageSource(messageSource);

        Constructor<LogbookResultsRestController> ctor = LogbookResultsRestController.class
                .getDeclaredConstructor(ReferralTypeService.class);
        ctor.setAccessible(true);
        controller = ctor.newInstance(mock(ReferralTypeService.class));

        persistService = mock(LogbookResultsPersistService.class);
        ReflectionTestUtils.setField(controller, "logbookPersistService", persistService);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        ReflectionTestUtils.setField(FormFields.class, "instance", originalFormFields);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", originalMessages);
    }

    @Test
    public void showReactLogbookResultsUpdate_bindingErrors_returnsBadRequestWithoutPersisting() throws Exception {
        MockHttpServletRequest request = authenticatedRequest();
        ReflectionTestUtils.setField(controller, "request", request);

        LogbookResultsForm form = new LogbookResultsForm();
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(form, "form");
        bindingResult.reject("result.invalid", "Invalid result payload");

        ResponseEntity<Map<String, ?>> response = controller.showReactLogbookResultsUpdate(request, form,
                bindingResult);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Invalid result payload", response.getBody().get("error"));
        verify(persistService, never()).persistDataSet(any(), any(), any());
    }

    @Test
    public void showReactLogbookResultsUpdate_stalePageWithSubmittedRows_returnsConflictWithoutPersisting()
            throws Exception {
        MockHttpServletRequest request = authenticatedRequest();
        ReflectionTestUtils.setField(controller, "request", request);
        List<List<TestResultItem>> emptyPages = new ArrayList<>();
        emptyPages.add(new ArrayList<>());
        request.getSession().setAttribute(ResultsPaging.RESULTS_ENTRY_SESSION_CACHE, emptyPages);

        TestResultItem staleRow = new TestResultItem();
        staleRow.setIsModified(true);
        staleRow.setResultValue("12.5");

        LogbookResultsForm form = new LogbookResultsForm();
        form.setTestResult(new ArrayList<>(Collections.singletonList(staleRow)));
        PagingBean paging = new PagingBean();
        paging.setCurrentPage("1");
        paging.setTotalPages("1");
        form.setPaging(paging);

        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<Map<String, ?>> response = controller.showReactLogbookResultsUpdate(request, form,
                bindingResult);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        assertEquals("This result was updated by another user since you loaded it.", response.getBody().get("error"));
        verify(persistService, never()).persistDataSet(any(), any(), any());
    }

    @Test
    public void showReactLogbookResultsUpdate_modifiedItemValidationErrors_returnsBadRequestWithoutPersisting()
            throws Exception {
        MockHttpServletRequest request = authenticatedRequest();
        ReflectionTestUtils.setField(controller, "request", request);

        TestResultItem sessionRow = new TestResultItem();
        sessionRow.setAccessionNumber("ACC-900");
        sessionRow.setTestName("Glucose");
        sessionRow.setResultType("N");
        List<List<TestResultItem>> pages = new ArrayList<>();
        pages.add(new ArrayList<>(Collections.singletonList(sessionRow)));
        request.getSession().setAttribute(ResultsPaging.RESULTS_ENTRY_SESSION_CACHE, pages);

        TestResultItem invalidModifiedRow = new TestResultItem();
        invalidModifiedRow.setAccessionNumber("ACC-900");
        invalidModifiedRow.setTestName("Glucose");
        invalidModifiedRow.setResultType("N");
        invalidModifiedRow.setIsModified(true);
        invalidModifiedRow.setResultValue("INVALID");

        LogbookResultsForm form = new LogbookResultsForm();
        form.setTestResult(new ArrayList<>(Collections.singletonList(invalidModifiedRow)));
        PagingBean paging = new PagingBean();
        paging.setCurrentPage("1");
        paging.setTotalPages("1");
        form.setPaging(paging);

        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<Map<String, ?>> response = controller.showReactLogbookResultsUpdate(request, form,
                bindingResult);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals("Errors for accession number ACC-900 : Validation failed for Glucose",
                response.getBody().get("error"));
        verify(persistService, never()).persistDataSet(any(), any(), any());
    }

    private MockHttpServletRequest authenticatedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(1);
        request.getSession().setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        return request;
    }
}
