package org.openelisglobal.microbiology.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.function.Predicate;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.form.MicroReportReleaseRequestForm;
import org.openelisglobal.microbiology.valueholder.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class MicroAstReportChoiceService {
    private static final ObjectMapper JSON = new ObjectMapper()
            .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    private final MicroAstReportChoiceDAO choices;
    private final MicroAstReadingDAO readings;
    private final MicroAstRunDAO runs;
    private final MicroAstRunAntibioticDAO runAntibiotics;
    private final MicroIsolateDAO isolates;
    private final MicroCaseActivityDAO activities;
    private final MicroCaseAuthorizationService authorization;

    public MicroAstReportChoiceService(MicroAstReportChoiceDAO choices, MicroAstReadingDAO readings,
            MicroAstRunDAO runs, MicroAstRunAntibioticDAO runAntibiotics, MicroIsolateDAO isolates,
            MicroCaseActivityDAO activities, MicroCaseAuthorizationService authorization) {
        this.choices = choices;
        this.readings = readings;
        this.runs = runs;
        this.runAntibiotics = runAntibiotics;
        this.isolates = isolates;
        this.activities = activities;
        this.authorization = authorization;
    }

    @Transactional
    public int clear(String isolateId) {
        int cleared = 0;
        for (var choice : choices.getByIsolateId(isolateId)) {
            choices.delete(choice);
            cleared++;
        }
        return cleared;
    }

    public List<MicroAstReportChoice> getChoices(String isolateId) {
        return choices.getByIsolateId(isolateId);
    }

    public Set<String> getUnselectedValidatedAntibioticIds(String isolateId) {
        Set<String> ids = new HashSet<>();
        for (var run : runs.getByIsolateId(isolateId))
            if (MicroAstRunStatus.REVIEWED.name().equals(run.getStatus())) {
                latest(run.getId()).forEach(r -> ids.add(r.getAntibioticId()));
                runAntibiotics.getNotTestedByRunIds(List.of(run.getId())).forEach(a -> ids.remove(a.getAntibioticId()));
            }
        getChoices(isolateId).forEach(c -> ids.remove(c.getAntibioticId()));
        return ids;
    }

    public record AstNotPerformedRecord(MicroReportReleaseRequestForm.AstNotPerformed reason, String statement,
            String amendmentId) {
    }

    public Map<String, AstNotPerformedRecord> getAstNotPerformed(String caseId) {
        Map<String, AstNotPerformedRecord> latest = new HashMap<>();
        for (var activity : activities.getByCaseId(caseId))
            if (MicroCaseActivityType.AST_NOT_PERFORMED_RECORDED.name().equals(activity.getActivityType()))
                try {
                    var data = JSON.readTree(activity.getStructuredData());
                    var reason = JSON.treeToValue(data, MicroReportReleaseRequestForm.AstNotPerformed.class);
                    latest.put(reason.isolateId(), new AstNotPerformedRecord(reason, activity.getNote(),
                            data.path("amendmentId").textValue()));
                } catch (JsonProcessingException error) {
                    throw new IllegalStateException(error);
                }
        return latest;
    }

    public List<String> newerAttemptReadingIds(String isolateId) {
        var isolateRuns = runs.getByIsolateId(isolateId);
        var ids = new ArrayList<String>();
        for (var choice : choices.getByIsolateId(isolateId)) {
            var chosen = readings.get(choice.getReadingId()).orElseThrow();
            if (!printed(chosen))
                continue;
            isolateRuns.stream().dropWhile(run -> !run.getId().equals(chosen.getAstRunId())).skip(1)
                    .filter(run -> MicroAstRunStatus.REVIEWED.name().equals(run.getStatus())
                            && Set.of("REPEAT", "RETEST").contains(run.getAttemptType()))
                    .flatMap(run -> newerResultId(run.getId(), choice.getAntibioticId()).stream())
                    .reduce((older, newer) -> newer).ifPresent(ids::add);
        }
        return ids;
    }

    private Optional<String> newerResultId(String runId, String antibioticId) {
        return latest(runId).stream().filter(r -> r.getAntibioticId().equals(antibioticId)).map(MicroAstReading::getId)
                .findFirst().or(() -> runAntibiotics.getByRunIdAndAntibioticId(runId, antibioticId)
                        .filter(agent -> agent.getNotTestedReason() != null).map(MicroAstRunAntibiotic::getId));
    }

    @Transactional
    public List<String> dropNotTested(MicroAstRun run, Predicate<String> antibioticIds) {
        var notTested = runAntibiotics.getNotTestedByRunIds(List.of(run.getId())).stream()
                .map(MicroAstRunAntibiotic::getAntibioticId).filter(antibioticIds).toList();
        var dropped = new ArrayList<String>();
        for (var choice : choices.getByIsolateId(run.getIsolateId()))
            if (notTested.contains(choice.getAntibioticId())) {
                choices.delete(choice);
                dropped.add(choice.getAntibioticId());
            }
        return dropped;
    }

    public boolean printed(MicroAstReading reading) {
        return runAntibiotics.getByRunIdAndAntibioticId(reading.getAstRunId(), reading.getAntibioticId())
                .map(MicroAstRunAntibiotic::isReported).orElse(true);
    }

    public Map<String, MicroAstRunAntibiotic> getNotTested(String isolateId) {
        var chosen = getChoices(isolateId).stream().map(MicroAstReportChoice::getAntibioticId).toList();
        var reviewed = runs.getByIsolateId(isolateId).stream()
                .filter(run -> MicroAstRunStatus.REVIEWED.name().equals(run.getStatus())).map(MicroAstRun::getId)
                .toList();
        Map<String, MicroAstRunAntibiotic> notTested = new HashMap<>();
        for (var agent : runAntibiotics.getNotTestedByRunIds(reviewed))
            if (!chosen.contains(agent.getAntibioticId()))
                notTested.put(agent.getAntibioticId(), agent);
        return notTested;
    }

    public List<MicroAstReading> getSelectedReadings(String isolateId) {
        return choices.getByIsolateId(isolateId).stream().map(c -> eligible(isolateId, c.getReadingId())).toList();
    }

    public Map<String, MicroAstReading> reportedOrLatest(String isolateId) {
        Map<String, MicroAstReading> readings = new java.util.HashMap<>();
        for (var run : runs.getByIsolateId(isolateId)) {
            if (List.of("CANCELLED", "INVALIDATED", "RERUN_REQUIRED", "QC_FAILED").contains(run.getStatus()))
                continue;
            for (var reading : latest(run.getId()))
                readings.merge(reading.getAntibioticId(), reading,
                        (a, b) -> b.getCreatedAt().after(a.getCreatedAt()) ? b : a);
        }
        readings.keySet().removeAll(getNotTested(isolateId).keySet());
        for (var choice : choices.getByIsolateId(isolateId))
            try {
                var reading = eligible(isolateId, choice.getReadingId());
                readings.put(reading.getAntibioticId(), reading);
            } catch (MicroAstConflictException stale) {
                readings.remove(choice.getAntibioticId());
                LogEvent.logWarn(getClass().getSimpleName(), "reportedOrLatest",
                        "AST report choice " + choice.getId() + " no longer holds; agent left out");
            }
        return readings;
    }

    public Map<String, MicroAstReading> reviewedReadings(String isolateId) {
        var readings = reportedOrLatest(isolateId);
        readings.values().removeIf(reading -> runs.get(reading.getAstRunId())
                .filter(run -> MicroAstRunStatus.REVIEWED.name().equals(run.getStatus())).isEmpty());
        return readings;
    }

    @Transactional
    public MicroAstReportChoice select(String isolateId, String antibioticId, String readingId, String reason,
            String actor) {
        var isolate = isolates.get(isolateId).orElseThrow();
        authorization.requireWrite(isolate.getCaseId(), actor, Constants.ROLE_VALIDATION);
        MicroCaseServiceImpl.requireText(reason, "reason");
        var reading = eligible(isolateId, readingId);
        if (!Objects.equals(antibioticId, reading.getAntibioticId()))
            throw new MicroAstConflictException("AST_REPORT_AGENT_MISMATCH");
        var choice = choices.getByIsolateId(isolateId).stream().filter(c -> antibioticId.equals(c.getAntibioticId()))
                .findFirst().orElse(null);
        String previous = choice == null ? null : choice.getReadingId();
        if (choice == null) {
            choice = new MicroAstReportChoice();
            choice.setIsolateId(isolateId);
            choice.setAntibioticId(antibioticId);
        }
        choice.setReadingId(readingId);
        choice.setSelectedBy(actor);
        choice.setSelectedAt(MicroCaseServiceImpl.now());
        if (previous == null)
            choices.insert(choice);
        else
            choices.update(choice);
        var event = new MicroCaseActivity();
        event.setCaseId(isolate.getCaseId());
        event.setActivityType("AST_REPORTABLE_SELECTED");
        event.setPerformedBy(actor);
        event.setOccurredAt(MicroCaseServiceImpl.now());
        event.setNote(reason.trim());
        event.setStructuredData("{\"isolateId\":\"" + isolateId + "\",\"antibioticId\":\"" + antibioticId
                + "\",\"beforeReadingId\":\"" + previous + "\",\"afterReadingId\":\"" + readingId + "\"}");
        activities.insert(event);
        synchronize(isolateId);
        return choice;
    }

    @Transactional
    public void defaultFromReviewedRun(MicroAstRun run, String actor) {
        var chosen = getChoices(run.getIsolateId());
        for (var reading : latest(run.getId())) {
            if (chosen.stream().anyMatch(c -> c.getAntibioticId().equals(reading.getAntibioticId())))
                continue;
            var c = new MicroAstReportChoice();
            c.setIsolateId(run.getIsolateId());
            c.setAntibioticId(reading.getAntibioticId());
            c.setReadingId(reading.getId());
            c.setSelectedBy(actor);
            c.setSelectedAt(MicroCaseServiceImpl.now());
            choices.insert(c);
        }
    }

    public List<MicroAstReading> latest(String runId) {
        Map<String, MicroAstReading> latest = new LinkedHashMap<>();
        for (var r : readings.getByRunId(runId))
            latest.put(r.getAntibioticId(), r);
        return List.copyOf(latest.values());
    }

    private MicroAstReading eligible(String isolateId, String readingId) {
        var r = readings.get(readingId).orElseThrow(() -> new IllegalArgumentException("AST reading not found"));
        var run = runs.get(r.getAstRunId()).orElseThrow();
        var isolate = isolates.get(isolateId).orElseThrow();
        if (!isolateId.equals(run.getIsolateId()) || isolate.getCancelledAt() != null
                || !"REVIEWED".equals(run.getStatus())
                || latest(run.getId()).stream().noneMatch(candidate -> readingId.equals(candidate.getId())))
            throw new MicroAstConflictException("AST_REPORT_READING_NOT_VALIDATED");
        return r;
    }

    private void synchronize(String isolateId) {
        var selected = getSelectedReadings(isolateId).stream().map(MicroAstReading::getAstRunId)
                .collect(java.util.stream.Collectors.toSet());
        for (var run : runs.getByIsolateId(isolateId)) {
            run.setReportable(selected.contains(run.getId()));
            runs.update(run);
        }
    }

    @Transactional
    public void restore(String caseId, org.openelisglobal.microbiology.form.MicroPatientReportForm baseline,
            String actor) {
        for (var isolate : isolates.getByCaseId(caseId)) {
            var expected = baseline.isolates.stream().filter(i -> i.id().equals(isolate.getId()))
                    .flatMap(i -> i.susceptibilities().stream()).toList();
            for (var choice : choices.getByIsolateId(isolate.getId())) {
                var prior = expected.stream().filter(r -> r.antibioticId().equals(choice.getAntibioticId())).findFirst()
                        .orElse(null);
                if (prior == null)
                    choices.delete(choice);
                else {
                    choice.setReadingId(prior.readingId());
                    choice.setSelectedBy(actor);
                    choice.setSelectedAt(MicroCaseServiceImpl.now());
                    choices.update(choice);
                }
            }
            var current = choices.getByIsolateId(isolate.getId());
            for (var prior : expected) {
                if (current.stream().anyMatch(c -> c.getAntibioticId().equals(prior.antibioticId())))
                    continue;
                var choice = new MicroAstReportChoice();
                choice.setAntibioticId(prior.antibioticId());
                choice.setReadingId(prior.readingId());
                choice.setSelectedBy(actor);
                choice.setSelectedAt(MicroCaseServiceImpl.now());
                choice.setIsolateId(isolate.getId());
                choices.insert(choice);
            }
            for (var choice : choices.getByIsolateId(isolate.getId())) {
                var run = readings.get(choice.getReadingId()).flatMap(r -> runs.get(r.getAstRunId())).orElse(null);
                if (run != null && "RERUN_REQUIRED".equals(run.getStatus())) {
                    run.setStatus("REVIEWED");
                    runs.update(run);
                }
            }
            if (isolate.getCancelledAt() == null)
                synchronize(isolate.getId());
        }
    }

    public static String interpretation(MicroAstReading r) {
        return r.getOverrideInterpretation() == null ? r.getInterpretation() : r.getOverrideInterpretation();
    }
}
