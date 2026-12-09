package org.openelisglobal.reports.action.implementation.reportBeans;

import static org.junit.Assert.assertEquals;

import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.reports.action.implementation.reportBeans.CSVColumnBuilder.Strategy;
import org.springframework.beans.factory.annotation.Autowired;

public class CSVColumnBuilderStatusIntegrationTest extends BaseWebContextSensitiveTest {

    @Autowired
    private IStatusService statusService;

    @Before
    public void ensureStatusRows() {
        for (String name : new String[] { "RejectedByReferenceLab", "Finalized" }) {
            jdbcTemplate.update("INSERT INTO clinlims.status_of_sample (id, code, status_type, name, description)"
                    + " SELECT (SELECT COALESCE(MAX(id), 0) + 1 FROM clinlims.status_of_sample), 1, 'ANALYSIS', ?, ?"
                    + " WHERE NOT EXISTS (SELECT 1 FROM clinlims.status_of_sample"
                    + "   WHERE name = ? AND status_type = 'ANALYSIS')", name, name, name);
        }
        statusService.refreshCache();
    }

    @Test
    public void rejectedByReferenceLabExportsItsOwnLabel() throws Exception {
        CSVColumnBuilder builder = new CSVColumnBuilder(null) {
            @Override
            public void makeSQL() {
            }
        };
        CSVColumnBuilder.CSVColumn column = builder.new CSVColumn("status", "STATUS", Strategy.ANALYSIS_STATUS);

        assertEquals("Rejet - Laboratoire de reference",
                column.translate(statusService.getStatusID(AnalysisStatus.RejectedByReferenceLab), "ACC-1"));
        assertEquals("Validation_Biologique",
                column.translate(statusService.getStatusID(AnalysisStatus.Finalized), "ACC-1"));
    }
}
