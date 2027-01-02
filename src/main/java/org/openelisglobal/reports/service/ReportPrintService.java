package org.openelisglobal.reports.service;

import jakarta.servlet.http.HttpServletResponse;
import org.openelisglobal.reports.action.implementation.IReportCreator;
import org.openelisglobal.reports.form.ReportForm;

public interface ReportPrintService {

    void printReport(IReportCreator reportCreator, String reportName, ReportForm form, String sysUserId,
            HttpServletResponse response);
}
