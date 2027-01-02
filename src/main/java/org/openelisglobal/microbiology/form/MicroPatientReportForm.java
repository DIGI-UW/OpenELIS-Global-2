package org.openelisglobal.microbiology.form;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.*;

public class MicroPatientReportForm {
    public String caseId, labUnitId, labUnitName, classification, releaseType;
    public Integer reportVersion;
    public Timestamp releasedAt;
    public List<Test> initial = new ArrayList<>(), additional = new ArrayList<>();
    public List<Culture> cultures = new ArrayList<>();
    public List<Isolate> isolates = new ArrayList<>();
    public List<Note> notes = new ArrayList<>();
    public int validatedResults;

    public record Test(String analysisId, String name, List<Value> values, String performingLab) {
    }

    public record Value(String resultId, String componentId, String component, String value) {
    }

    public record Lab(String name, String number, @JsonInclude(JsonInclude.Include.NON_NULL) List<String> agents) {
    }

    public record Culture(String id, String label, String outcome, Timestamp inoculatedAt, Timestamp outcomeAt,
            BigDecimal incubationHours, String colonyCount, Lab lab) {
        public Culture(String id, String label, String outcome, Timestamp inoculatedAt, Timestamp outcomeAt,
                BigDecimal incubationHours) {
            this(id, label, outcome, inoculatedAt, outcomeAt, incubationHours, null, null);
        }
    }

    public record Isolate(String id, String label, String organism, List<Susceptibility> susceptibilities, int tested,
            Lab identificationLab, List<Lab> astLabs) {
        public Isolate(String id, String label, String organism, List<Susceptibility> susceptibilities, int tested) {
            this(id, label, organism, susceptibilities, tested, null, List.of());
        }
    }

    public record Susceptibility(String antibioticId, String agent, String readingId, String runId, String raw,
            String units, String interpretation, String standard, String version, String matchedBy,
            String clinicalContext, boolean manualInterpretation, String breakpointSiteOfInfection) {
        public Susceptibility(String antibioticId, String agent, String readingId, String runId, String raw,
                String units, String interpretation, String standard, String version, String matchedBy) {
            this(antibioticId, agent, readingId, runId, raw, units, interpretation, standard, version, matchedBy, null);
        }

        public Susceptibility(String antibioticId, String agent, String readingId, String runId, String raw,
                String units, String interpretation, String standard, String version, String matchedBy,
                String clinicalContext) {
            this(antibioticId, agent, readingId, runId, raw, units, interpretation, standard, version, matchedBy,
                    clinicalContext, false, null);
        }
    }

    public record Note(String text, String author, Timestamp at, String targetType, String targetId, boolean fromRule) {
        public Note(String text, String author, Timestamp at) {
            this(text, author, at, null, null, false);
        }
    }

    public record Version(String id, int number, String type, Timestamp at, String by, MicroPatientReportForm report) {
    }

    public static class Selection {
        public boolean selected;
    }
}
