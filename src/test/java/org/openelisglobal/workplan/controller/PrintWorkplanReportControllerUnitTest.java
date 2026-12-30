package org.openelisglobal.workplan.controller;

import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.workplan.form.WorkplanForm;
import org.springframework.context.MessageSource;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;

public class PrintWorkplanReportControllerUnitTest {

    private Object originalMessageSource;

    @Before
    public void setUp() {
        Object messageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");
        originalMessageSource = messageUtil == null ? null : ReflectionTestUtils.getField(messageUtil, "messageSource");
        MessageUtil.setMessageSource(new StaticMessageSource());
    }

    @After
    public void restoreMessageSource() {
        MessageUtil.setMessageSource((MessageSource) originalMessageSource);
    }

    @Test
    public void nullFormReturnsThroughValidationErrorPath() {
        MockHttpServletResponse response = invoke(null, new BeanPropertyBindingResult(new Object(), "form"));

        assertTrue(response.getContentAsByteArray().length > 0);
    }

    @Test
    public void existingBindingErrorsReturnThroughValidationErrorPath() {
        WorkplanForm form = new WorkplanForm();
        form.setType("test");
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(form, "form");
        result.reject("error.invalid");

        MockHttpServletResponse response = invoke(form, result);

        assertTrue(response.getContentAsByteArray().length > 0);
    }

    @Test
    public void nullWorkplanTypeReturnsThroughValidationErrorPath() {
        WorkplanForm form = new WorkplanForm();
        form.setType(null);

        MockHttpServletResponse response = invoke(form, new BeanPropertyBindingResult(form, "form"));

        assertTrue(response.getContentAsByteArray().length > 0);
    }

    @Test
    public void emptyWorkplanTypeReturnsThroughValidationErrorPath() {
        WorkplanForm form = new WorkplanForm();
        form.setType("");

        MockHttpServletResponse response = invoke(form, new BeanPropertyBindingResult(form, "form"));

        assertTrue(response.getContentAsByteArray().length > 0);
    }

    @Test
    public void blankWorkplanTypeReturnsThroughValidationErrorPath() {
        WorkplanForm form = new WorkplanForm();
        form.setType("   ");

        MockHttpServletResponse response = invoke(form, new BeanPropertyBindingResult(form, "form"));

        assertTrue(response.getContentAsByteArray().length > 0);
    }

    private MockHttpServletResponse invoke(WorkplanForm form, BeanPropertyBindingResult result) {
        PrintWorkplanReportController controller = new PrintWorkplanReportController();
        MockHttpServletResponse response = new MockHttpServletResponse();
        controller.showPrintWorkplanReport(new MockHttpServletRequest(), response, form, result);
        return response;
    }
}
