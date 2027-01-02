package org.openelisglobal.reports.service;

import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.sql.SQLException;
import java.text.ParseException;
import java.util.HashMap;
import net.sf.jasperreports.engine.JRException;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.reports.action.implementation.IReportCreator;
import org.openelisglobal.reports.form.ReportForm;
import org.openpdf.text.DocumentException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class ReportPrintServiceImpl implements ReportPrintService {

    @Autowired
    private ServletContext context;

    private String reportPath = null;
    private String imagesPath = null;

    @Override
    public void printReport(IReportCreator reportCreator, String reportName, ReportForm form, String sysUserId,
            HttpServletResponse response) {
        reportCreator.setSystemUserId(sysUserId);
        reportCreator.setRequestedReport(reportName);
        reportCreator.initializeReport(form);
        reportCreator.setReportPath(getReportPath());

        HashMap<String, String> parameterMap = (HashMap<String, String>) reportCreator.getReportParameters();
        parameterMap.put("SUBREPORT_DIR", getReportPath());
        parameterMap.put("imagesPath", getImagesPath());

        try {
            response.setContentType(reportCreator.getContentType());
            String responseHeaderName = reportCreator.getResponseHeaderName();
            String responseHeaderContent = reportCreator.getResponseHeaderContent();
            if (!GenericValidator.isBlankOrNull(responseHeaderName)
                    && !GenericValidator.isBlankOrNull(responseHeaderContent)) {
                response.setHeader(responseHeaderName, responseHeaderContent);
            }

            byte[] bytes = reportCreator.runReport();

            response.setContentLength(bytes.length);

            ServletOutputStream servletOutputStream = response.getOutputStream();

            servletOutputStream.write(bytes, 0, bytes.length);
            servletOutputStream.flush();
            servletOutputStream.close();
        } catch (IOException | SQLException | JRException | DocumentException | ParseException e) {
            LogEvent.logError(e);
        }
    }

    private String getReportPath() {
        String reportPath = getReportPathValue();
        if (reportPath.endsWith(File.separator)) {
            return reportPath;
        } else {
            return reportPath + File.separator;
        }
    }

    private String getReportPathValue() {
        if (reportPath == null) {
            ClassLoader classLoader = getClass().getClassLoader();
            reportPath = classLoader.getResource("reports").getPath();
            try {
                reportPath = URLDecoder.decode(reportPath, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                LogEvent.logError(e);
                throw new LIMSRuntimeException(e);
            }
        }
        return reportPath;
    }

    private String getImagesPath() {
        if (imagesPath == null) {
            imagesPath = context.getRealPath("") + "static" + File.separator + "images" + File.separator;
            try {
                imagesPath = URLDecoder.decode(imagesPath, "UTF-8");
            } catch (UnsupportedEncodingException e) {
                LogEvent.logError(e);
                throw new LIMSRuntimeException(e);
            }
        }
        return imagesPath;
    }
}
