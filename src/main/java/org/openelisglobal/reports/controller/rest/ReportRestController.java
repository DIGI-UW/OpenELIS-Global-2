package org.openelisglobal.reports.controller.rest;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.InvocationTargetException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.reports.action.implementation.IReportCreator;
import org.openelisglobal.reports.action.implementation.ReportImplementationFactory;
import org.openelisglobal.reports.form.ReportForm;
import org.openelisglobal.reports.service.ReportPrintService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping(value = "/rest/")
@PreAuthorize("hasAnyRole('RESULTS', 'REPORTS', 'PATHOLOGIST', 'CYTOPATHOLOGIST', 'ADMIN')")
public class ReportRestController extends BaseRestController {

    @Autowired
    private ReportPrintService reportPrintService;

    @RequestMapping(value = "ReportPrint", method = RequestMethod.POST)
    @ResponseBody
    public void showReportPrint(@RequestBody ReportForm form, HttpServletRequest request, HttpServletResponse response)
            throws IllegalAccessException, InvocationTargetException, NoSuchMethodException {

        LogEvent.logTrace("ReportController", "Log GET ", form.getReport());
        IReportCreator reportCreator = ReportImplementationFactory.getReportCreator(form.getReport());

        if (reportCreator != null) {
            reportPrintService.printReport(reportCreator, form.getReport(), form, getSysUserId(request), response);
        }
    }
}
