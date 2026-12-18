package org.openelisglobal.dataexchange.orderresult;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.mockito.Mockito.when;

import ca.uhn.hl7v2.model.v251.group.ORU_R01_ORDER_OBSERVATION;
import ca.uhn.hl7v2.model.v251.group.ORU_R01_PATIENT_RESULT;
import ca.uhn.hl7v2.model.v251.message.ORU_R01;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dataexchange.order.valueholder.ElectronicOrder;
import org.openelisglobal.dataexchange.orderresult.OrderResponseWorker.Event;
import org.openelisglobal.dataexchange.resultreporting.beans.CodedValueXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.ResultReportXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.ResultXmit;
import org.openelisglobal.dataexchange.resultreporting.beans.TestResultsXmit;
import org.openelisglobal.dataexchange.service.order.ElectronicOrderService;

@RunWith(MockitoJUnitRunner.class)
public class OrderResponseWorkerTest {

    private static final String SAMPLE_OML_ORDER_1 = "MSH|^~\\&|iSantePlus|FAC1|OpenELIS|LAB1|20260101120000||OML^O21|MSG1|P|2.5.1\r"
            + "PID|1||PAT-001||Doe^Jane\r" + "ORC|NW|EXT-1\r" + "OBR|1|EXT-1||1234-5^CBC^LN\r";

    private static final String SAMPLE_OML_ORDER_2 = "MSH|^~\\&|iSantePlus|FAC1|OpenELIS|LAB1|20260101120000||OML^O21|MSG2|P|2.5.1\r"
            + "PID|1||PAT-002||Smith^John\r" + "ORC|NW|EXT-2\r" + "OBR|1|EXT-2||6789-0^HIV^LN\r";

    @Mock
    private ElectronicOrderService eOrderService;

    @InjectMocks
    private OrderResponseWorker worker;

    @Test
    public void createReport_generatesDistinctMessageControlIdsForConsecutiveReports() throws Exception {
        ResultReportXmit report = new ResultReportXmit();
        report.setTestResults(Collections.emptyList());

        worker.createReport(report);
        String firstId = worker.getHl7Message().getMSH().getMsh10_MessageControlID().getValue();

        worker.createReport(report);
        String secondId = worker.getHl7Message().getMSH().getMsh10_MessageControlID().getValue();

        assertNotEquals(firstId, secondId);
        int firstSeq = Integer.parseInt(firstId.substring(firstId.length() - 5));
        int secondSeq = Integer.parseInt(secondId.substring(secondId.length() - 5));
        assertEquals((firstSeq % 99999) + 1, secondSeq);
    }

    @Test
    public void createReport_attachesNteToEachObservationInsteadOfOverwritingFirst() throws Exception {
        when(eOrderService.getElectronicOrdersByExternalId("EXT-1")).thenReturn(List.of(eOrder(SAMPLE_OML_ORDER_1)));

        TestResultsXmit order = testResults("EXT-1", "ACC-1", Event.FINAL_RESULT, "Hemoglobin", "Note for results",
                List.of(stringResult("1111-1", "12.5"), stringResult("2222-2", "13.0")));

        ResultReportXmit report = new ResultReportXmit();
        report.setTestResults(List.of(order));

        worker.createReport(report);
        ORU_R01 message = worker.getHl7Message();

        ORU_R01_ORDER_OBSERVATION orderObs = message.getPATIENT_RESULT(0).getORDER_OBSERVATION(0);
        assertEquals(2, orderObs.getOBSERVATIONReps());
        assertEquals("1", orderObs.getOBSERVATION(0).getOBX().getObx1_SetIDOBX().getValue());
        assertEquals("2", orderObs.getOBSERVATION(1).getOBX().getObx1_SetIDOBX().getValue());
        assertEquals("Note for results", orderObs.getOBSERVATION(0).getNTE().getComment(0).getValue());
        assertEquals("Note for results", orderObs.getOBSERVATION(1).getNTE().getComment(0).getValue());
    }

    @Test
    public void createReport_preservesMultipleOrdersInSeparatePatientResultGroups() throws Exception {
        when(eOrderService.getElectronicOrdersByExternalId("EXT-1")).thenReturn(List.of(eOrder(SAMPLE_OML_ORDER_1)));
        when(eOrderService.getElectronicOrdersByExternalId("EXT-2")).thenReturn(List.of(eOrder(SAMPLE_OML_ORDER_2)));

        TestResultsXmit order1 = testResults("EXT-1", "ACC-1", Event.FINAL_RESULT, "CBC", "Note 1",
                List.of(stringResult("1234-5", "Normal")));
        TestResultsXmit order2 = testResults("EXT-2", "ACC-2", Event.PRELIMINARY_RESULT, "HIV", "Note 2",
                List.of(stringResult("6789-0", "Negative")));

        ResultReportXmit report = new ResultReportXmit();
        report.setTestResults(List.of(order1, order2));

        worker.createReport(report);
        ORU_R01 message = worker.getHl7Message();

        assertEquals(2, message.getPATIENT_RESULTReps());

        ORU_R01_PATIENT_RESULT first = message.getPATIENT_RESULT(0);
        assertEquals("PAT-001", first.getPATIENT().getPID().getPatientIdentifierList(0).getIDNumber().getValue());
        assertEquals("ACC-1",
                first.getORDER_OBSERVATION(0).getORC().getOrc3_FillerOrderNumber().getEi1_EntityIdentifier().getValue());
        assertEquals("F", first.getORDER_OBSERVATION(0).getOBR().getObr25_ResultStatus().getValue());
        assertEquals("Note 1", first.getORDER_OBSERVATION(0).getOBSERVATION(0).getNTE().getComment(0).getValue());

        ORU_R01_PATIENT_RESULT second = message.getPATIENT_RESULT(1);
        assertEquals("PAT-002", second.getPATIENT().getPID().getPatientIdentifierList(0).getIDNumber().getValue());
        assertEquals("ACC-2", second.getORDER_OBSERVATION(0).getORC().getOrc3_FillerOrderNumber()
                .getEi1_EntityIdentifier().getValue());
        assertEquals("P", second.getORDER_OBSERVATION(0).getOBR().getObr25_ResultStatus().getValue());
        assertEquals("Note 2", second.getORDER_OBSERVATION(0).getOBSERVATION(0).getNTE().getComment(0).getValue());
    }

    @Test
    public void createReport_doesNotLeakPreviousOriginalMessageWhenNextOrderHasNoElectronicOrder() throws Exception {
        when(eOrderService.getElectronicOrdersByExternalId("EXT-1")).thenReturn(List.of(eOrder(SAMPLE_OML_ORDER_1)));
        when(eOrderService.getElectronicOrdersByExternalId("EXT-MISSING")).thenReturn(Collections.emptyList());

        TestResultsXmit order1 = testResults("EXT-1", "ACC-1", Event.FINAL_RESULT, "CBC", "Note 1",
                List.of(stringResult("1234-5", "Normal")));
        TestResultsXmit order2 = testResults("EXT-MISSING", "ACC-2", Event.FINAL_RESULT, "HIV", "Note 2",
                List.of(stringResult("6789-0", "Negative")));

        ResultReportXmit report = new ResultReportXmit();
        report.setTestResults(List.of(order1, order2));

        worker.createReport(report);
        ORU_R01 message = worker.getHl7Message();

        assertEquals(2, message.getPATIENT_RESULTReps());
        assertEquals("PAT-001",
                message.getPATIENT_RESULT(0).getPATIENT().getPID().getPatientIdentifierList(0).getIDNumber().getValue());
        assertNull(message.getPATIENT_RESULT(1).getPATIENT().getPID().getPatientIdentifierList(0).getIDNumber()
                .getValue());
    }

    private ElectronicOrder eOrder(String hl7Data) {
        ElectronicOrder order = new ElectronicOrder();
        order.setData(hl7Data);
        return order;
    }

    private TestResultsXmit testResults(String externalId, String accessionNumber, Event event, String testName,
            String notes, List<ResultXmit> results) {
        TestResultsXmit tr = new TestResultsXmit();
        tr.setReferringOrderNumber(externalId);
        tr.setAccessionNumber(accessionNumber);
        tr.setResultsEvent(event);
        CodedValueXmit test = new CodedValueXmit();
        test.setText(testName);
        tr.setTest(test);
        tr.setTestNotes(notes);
        tr.setResults(results);
        return tr;
    }

    private ResultXmit stringResult(String loinc, String text) {
        ResultXmit r = new ResultXmit();
        r.setTypeResult("ST");
        r.setLoinc(loinc);
        CodedValueXmit value = new CodedValueXmit();
        value.setText(text);
        r.setResult(value);
        return r;
    }
}
