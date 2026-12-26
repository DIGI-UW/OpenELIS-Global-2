package org.openelisglobal.dataexchange.resultreporting;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.openelisglobal.dataexchange.common.ITransmissionResponseHandler;
import org.openelisglobal.dataexchange.common.ReportTransmission;
import org.openelisglobal.dataexchange.resultreporting.beans.ResultReportXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.TestResultsXmit;
import org.openelisglobal.result.valueholder.Result;

public class ResultReportingTransferTest {

    @Test
    public void sendResults_sendsFullHl7ReportOnlyOnceForMultipleReferringOrders() {
        ReportTransmission transmission = mock(ReportTransmission.class);
        ResultReportingTransfer transfer = new ResultReportingTransfer(transmission);

        ResultReportXmit report = new ResultReportXmit();
        report.setTestResults(Arrays.asList(testResultWithOrder("ORD-1001"), testResultWithOrder("ORD-1001"),
                testResultWithOrder("ORD-1002")));
        List<Result> results = Collections.singletonList(new Result());

        transfer.sendResults(report, results, "https://example.org/hl7");

        verify(transmission, times(1)).sendHL7Report(eq(report), eq("https://example.org/hl7"),
                any(ITransmissionResponseHandler.class));
    }

    @Test
    public void sendResults_skipsWalkInEntriesAndSendsOnceWhenMixedWithReferringOrders() {
        ReportTransmission transmission = mock(ReportTransmission.class);
        ResultReportingTransfer transfer = new ResultReportingTransfer(transmission);

        ResultReportXmit report = new ResultReportXmit();
        report.setTestResults(Arrays.asList(testResultWithOrder(null), testResultWithOrder("   "),
                testResultWithOrder("ORD-2001"), testResultWithOrder("ORD-2002")));

        transfer.sendResults(report, Collections.emptyList(), "https://example.org/hl7");

        verify(transmission, times(1)).sendHL7Report(eq(report), eq("https://example.org/hl7"),
                any(ITransmissionResponseHandler.class));
    }

    @Test
    public void sendResults_doesNotSendWhenNoReferringOrderNumberPresent() {
        ReportTransmission transmission = mock(ReportTransmission.class);
        ResultReportingTransfer transfer = new ResultReportingTransfer(transmission);

        ResultReportXmit walkInOnly = new ResultReportXmit();
        walkInOnly.setTestResults(Arrays.asList(testResultWithOrder(null), testResultWithOrder("")));
        transfer.sendResults(walkInOnly, Collections.emptyList(), "https://example.org/hl7");

        ResultReportXmit emptyReport = new ResultReportXmit();
        emptyReport.setTestResults(Collections.emptyList());
        transfer.sendResults(emptyReport, Collections.emptyList(), "https://example.org/hl7");

        transfer.sendResults(new ResultReportXmit(), Collections.emptyList(), "https://example.org/hl7");
        transfer.sendResults(null, Collections.emptyList(), "https://example.org/hl7");

        verify(transmission, never()).sendHL7Report(any(), any(), any());
    }

    private static TestResultsXmit testResultWithOrder(String referringOrderNumber) {
        TestResultsXmit xmit = new TestResultsXmit();
        xmit.setReferringOrderNumber(referringOrderNumber);
        return xmit;
    }
}
