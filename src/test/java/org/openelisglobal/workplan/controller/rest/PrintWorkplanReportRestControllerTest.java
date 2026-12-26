package org.openelisglobal.workplan.controller.rest;

import static org.junit.Assert.assertEquals;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.Test;
import org.openelisglobal.workplan.form.WorkplanForm;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.validation.BeanPropertyBindingResult;

public class PrintWorkplanReportRestControllerTest {
    @Test
    public void emptyWorkplanTypeShouldReturnBadRequest() {
        PrintWorkplanReportRestController controller = new PrintWorkplanReportRestController();
        WorkplanForm form = new WorkplanForm();
        form.setType("");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.showRestPrintWorkplanReport(new MockHttpServletRequest(), response, form,
                new BeanPropertyBindingResult(form, "form"));

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
    }

    @Test
    public void nullWorkplanTypeShouldReturnBadRequest() {
        PrintWorkplanReportRestController controller = new PrintWorkplanReportRestController();
        WorkplanForm form = new WorkplanForm();
        form.setType(null);
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.showRestPrintWorkplanReport(new MockHttpServletRequest(), response, form,
                new BeanPropertyBindingResult(form, "form"));

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
    }

    @Test
    public void whitespaceWorkplanTypeShouldReturnBadRequest() {
        PrintWorkplanReportRestController controller = new PrintWorkplanReportRestController();
        WorkplanForm form = new WorkplanForm();
        form.setType("   ");
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.showRestPrintWorkplanReport(new MockHttpServletRequest(), response, form,
                new BeanPropertyBindingResult(form, "form"));

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
    }

    @Test
    public void nullFormShouldReturnBadRequest() {
        PrintWorkplanReportRestController controller = new PrintWorkplanReportRestController();
        MockHttpServletResponse response = new MockHttpServletResponse();

        controller.showRestPrintWorkplanReport(new MockHttpServletRequest(), response, null,
                new BeanPropertyBindingResult(new Object(), "form"));

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
    }

    @Test
    public void bindingErrorsShouldReturnBadRequest() {
        PrintWorkplanReportRestController controller = new PrintWorkplanReportRestController();
        WorkplanForm form = new WorkplanForm();
        form.setType("test");
        MockHttpServletResponse response = new MockHttpServletResponse();
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(form, "form");
        result.reject("invalid.form");

        controller.showRestPrintWorkplanReport(new MockHttpServletRequest(), response, form, result);

        assertEquals(HttpServletResponse.SC_BAD_REQUEST, response.getStatus());
    }
}