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
}