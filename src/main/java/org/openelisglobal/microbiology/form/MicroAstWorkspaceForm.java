package org.openelisglobal.microbiology.form;

import java.util.List;

public class MicroAstWorkspaceForm {
    public boolean canEnter, canValidate;
    public List<Isolate> isolates;
    public List<Option> standards;
    public MicroBreakpointDefaultForm defaultStandard;
    public MicroDstForm dst;

    public record Option(String id, String label) {
    }

    public record Assignment(String id, String panelId, String label, String provenance) {
    }

    public record Choice(String antibioticId, String readingId) {
    }

    public record Isolate(String id, String label, String organism, String protocol, String defaultPanelId,
            List<Option> panels, List<Assignment> assignments, List<MicroAstRunForm> runs, List<Choice> choices,
            org.openelisglobal.microbiology.service.MicroPerformingLab performingLab) {
    }

    public static class Action {
        @jakarta.validation.constraints.NotBlank
        public String isolateId;
        @jakarta.validation.constraints.NotBlank
        public String action;
        public String runId, readingId, panelId, technique, breakpointStandardId, antibioticId, interpretation, reason,
                note, analyzerCardId, analyzerInstrumentId, clinicalContext, performingLabId, referenceLabNumber;
        public boolean awaitAnalyzerResults;
        public boolean reported;
        public List<MicroLotSelectionRequestForm> lotSelections = List.of();
        public List<String> orderedAntibioticIds;
        public java.math.BigDecimal rawValue;
    }
}
