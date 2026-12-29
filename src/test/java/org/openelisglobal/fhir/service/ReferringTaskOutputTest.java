package org.openelisglobal.fhir.service;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Task;
import org.hl7.fhir.r4.model.Task.TaskStatus;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.junit.MockitoJUnitRunner;

/**
 * OGC-1814: every write of an order that came from the EMR updates the EMR's
 * referring Task, read back from the FHIR store with the outputs written the
 * last time. Each DiagnosticReport is referenced once however often the order
 * is written, and several orders of one referring Task keep each other's
 * reports.
 */
@RunWith(MockitoJUnitRunner.Silent.class)
public class ReferringTaskOutputTest {

    private static final String OUTPUT_SYSTEM = "http://openelis-global.org/task_output";

    @InjectMocks
    private TaskTransformServiceImpl transformService;

    private static Task.TaskOutputComponent output(String reference) {
        return new Task.TaskOutputComponent()
                .setType(new CodeableConcept().addCoding(new Coding(OUTPUT_SYSTEM, "DiagnosticReport", null)))
                .setValue(new Reference(reference));
    }

    private static Task order(TaskStatus status, String... reports) {
        Task task = new Task().setStatus(status);
        for (String report : reports) {
            task.addOutput(output(report));
        }
        return task;
    }

    private static List<String> outputs(Task task) {
        return task.getOutput().stream().map(output -> ((Reference) output.getValue()).getReference()).toList();
    }

    @Test
    public void aSecondWriteOfACompletedOrderLeavesOneOutputPerReport() {
        Task referring = new Task().setStatus(TaskStatus.REQUESTED);

        transformService.updateReferringTaskWithTaskInfo(referring,
                order(TaskStatus.COMPLETED, "DiagnosticReport/a", "DiagnosticReport/b"));
        transformService.updateReferringTaskWithTaskInfo(referring,
                order(TaskStatus.COMPLETED, "DiagnosticReport/a", "DiagnosticReport/b"));

        assertEquals(List.of("DiagnosticReport/a", "DiagnosticReport/b"), outputs(referring));
        assertEquals(TaskStatus.COMPLETED, referring.getStatus());
    }

    @Test
    public void aReferringTaskReadBackFromTheStoreGainsOnlyTheReportsItLacks() {
        Task referring = order(TaskStatus.COMPLETED,
                "http://fhir.openelis.org:8080/fhir/DiagnosticReport/a/_history/2");

        transformService.updateReferringTaskWithTaskInfo(referring,
                order(TaskStatus.COMPLETED, "DiagnosticReport/a", "DiagnosticReport/b"));

        assertEquals(List.of("http://fhir.openelis.org:8080/fhir/DiagnosticReport/a/_history/2", "DiagnosticReport/b"),
                outputs(referring));
    }

    @Test
    public void twoOrdersOfOneReferringTaskKeepEachOthersReports() {
        Task referring = new Task().setStatus(TaskStatus.REQUESTED);

        transformService.updateReferringTaskWithTaskInfo(referring, order(TaskStatus.COMPLETED, "DiagnosticReport/a"));
        transformService.updateReferringTaskWithTaskInfo(referring, order(TaskStatus.COMPLETED, "DiagnosticReport/c"));
        transformService.updateReferringTaskWithTaskInfo(referring, order(TaskStatus.COMPLETED, "DiagnosticReport/a"));

        assertEquals(List.of("DiagnosticReport/a", "DiagnosticReport/c"), outputs(referring));
    }

    @Test
    public void anOrderNotYetCompletedLeavesTheReferringTaskAsItIs() {
        Task referring = new Task().setStatus(TaskStatus.REQUESTED);

        transformService.updateReferringTaskWithTaskInfo(referring, order(TaskStatus.INPROGRESS));

        assertEquals(List.of(), outputs(referring));
        assertEquals(TaskStatus.REQUESTED, referring.getStatus());
    }
}
