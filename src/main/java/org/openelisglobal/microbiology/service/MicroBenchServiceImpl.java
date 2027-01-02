package org.openelisglobal.microbiology.service;

import java.util.*;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.microbiology.dao.*;
import org.openelisglobal.microbiology.form.*;
import org.openelisglobal.microbiology.valueholder.MicroCaseFinalReleaseState;
import org.openelisglobal.microbiology.valueholder.MicroCaseRole;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MicroBenchServiceImpl implements MicroBenchService {
    private final MicroCaseWorkspaceService workspace;
    private final MicroCultureService cultures;
    private final MicroIncomingItemDAO incoming;
    private final MicroCaseAnalysisDAO analyses;
    private final MicroCaseOrderDetailDAO details;
    private final MicrobiologyCaseAccessService access;
    private final MicroBenchCaseService writes;
    @org.springframework.beans.factory.annotation.Autowired
    private org.openelisglobal.referral.dao.ReferralDAO referrals;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseInoculationDAO inoculations;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseSearchDAO search;
    @org.springframework.beans.factory.annotation.Autowired
    private MicroCaseFinalRequirementsService requirements;

    public MicroBenchServiceImpl(MicroCaseWorkspaceService workspace, MicroCultureService cultures,
            MicroIncomingItemDAO incoming, MicroCaseAnalysisDAO analyses, MicroCaseOrderDetailDAO details,
            MicrobiologyCaseAccessService access, MicroBenchCaseService writes) {
        this.workspace = workspace;
        this.cultures = cultures;
        this.incoming = incoming;
        this.analyses = analyses;
        this.details = details;
        this.access = access;
        this.writes = writes;
    }

    @Transactional(readOnly = true)
    public MicroBenchPageForm search(MicroBenchQueryForm query, String actor) {
        var result = new MicroBenchPageForm();
        result.page = Math.max(1, query.page);
        result.pageSize = Math.max(1, Math.min(100, query.pageSize));
        // Normalize filters and enforce the same unit boundary as the case worklist.
        var eligibleUnits = search.getEligibleLabUnits().stream().map(IdValuePair::getId).toList();
        result.labUnits = workspace.search(query, actor).labUnits.stream()
                .filter(unit -> eligibleUnits.contains(unit.getId())).toList();
        Set<String> resultsUnits = access.permittedLabUnitIds(actor, Constants.ROLE_RESULTS);
        Set<String> validationUnits = access.permittedLabUnitIds(actor, Constants.ROLE_VALIDATION);
        Set<String> allowed = null;
        if (resultsUnits != null && validationUnits != null) {
            allowed = new HashSet<>(resultsUnits);
            allowed.addAll(validationUnits);
        }
        if (query.labUnitIds != null && !query.labUnitIds.isEmpty()) {
            if (allowed == null)
                allowed = new HashSet<>(query.labUnitIds);
            else
                allowed.retainAll(query.labUnitIds);
        }
        if (query.cultureFilter != null
                && !Set.of("", "AWAITING_INOCULATION", "CHECK_DUE", "FINAL_READ_DUE").contains(query.cultureFilter))
            throw new IllegalArgumentException("MICROBIOLOGY_BENCH_FILTER");
        // Resolve recursive referral ownership and conditional questionnaire
        // answers only for the explicit attention filter, before pagination.
        var attentionCaseIds = new LinkedHashSet<String>();
        if (query.needsAttention) {
            attentionCaseIds.addAll(search.referralAttentionCases());
            search.questionnaireCases(query, allowed).stream()
                    .filter(id -> requirements.blockers(id).stream().anyMatch(reason -> reason.contains("QUESTION")))
                    .forEach(attentionCaseIds::add);
        }
        var attentionIds = List.copyOf(attentionCaseIds);
        // Bind now through the same JDBC timestamp conversion as inoculation times.
        var now = new java.sql.Timestamp(System.currentTimeMillis());
        result.total = search.benchCount(query, allowed, requirements.requiredFields(), attentionIds, now);
        var selected = search.benchPage(query, allowed, requirements.requiredFields(), attentionIds, now);
        var shells = new HashMap<String, MicroCaseShellForm>();
        var culturesByCase = new HashMap<String, List<MicroCultureForm>>();
        var attentionByCase = new HashMap<String, List<String>>();
        var rows = new ArrayList<MicroBenchPageForm.Row>();
        boolean cultureGrain = "CHECK_DUE".equals(query.cultureFilter) || "FINAL_READ_DUE".equals(query.cultureFilter);
        for (var selection : selected) {
            String caseId = (String) selection[0];
            var shell = shells.computeIfAbsent(caseId, id -> workspace.get(id, actor));
            var cultureRows = culturesByCase.computeIfAbsent(caseId,
                    id -> cultures.getRows(id).stream().filter(r -> !r.receivedIsolate).toList());
            var base = attentionByCase.computeIfAbsent(caseId, this::caseAttention);
            var culture = cultureGrain
                    ? cultureRows.stream().filter(r -> r.id.equals(selection[1])).findFirst().orElse(null)
                    : null;
            var row = row(shell, culture, base, actor,
                    "AWAITING_INOCULATION".equals(query.cultureFilter) ? cultureRows : null);
            if (!cultureGrain)
                for (var item : cultureRows)
                    if (!"AWAITING_INOCULATION".equals(query.cultureFilter)
                            || Objects.equals(item.sourceSampleItemId, row.sampleItemId))
                        attention(row, item);
            rows.add(row);
        }
        result.rows = rows;
        return result;
    }

    @Transactional(readOnly = true)
    public List<MicroBenchPageForm.Row> selectedCases(String labUnitId, List<String> caseIds, String actor) {
        return selectedCases(labUnitId, caseIds, actor, false);
    }

    @Transactional(readOnly = true)
    public List<MicroBenchPageForm.Row> selectedCases(String labUnitId, List<String> caseIds, String actor,
            boolean awaitingInoculation) {
        if (labUnitId == null || !access.canReadLabUnit(actor, labUnitId))
            throw new org.springframework.security.access.AccessDeniedException("Lab unit rights required");
        if (caseIds == null || caseIds.isEmpty() || caseIds.size() > 100)
            throw new IllegalArgumentException("MICROBIOLOGY_BENCH_SELECTION");
        var selected = new ArrayList<MicroBenchPageForm.Row>();
        for (String caseId : new LinkedHashSet<>(caseIds)) {
            var shell = workspace.get(caseId, actor);
            if (!labUnitId.equals(shell.labUnitId))
                throw new org.springframework.security.access.AccessDeniedException("Case lab unit access required");
            if (MicroCaseFinalReleaseState.FINAL_RELEASED.name().equals(shell.finalReleaseState)
                    || "REJECTED".equals(shell.caseStatus))
                continue;
            var cultureRows = cultures.getRows(caseId).stream().filter(row -> !row.receivedIsolate).toList();
            if (awaitingInoculation) {
                var pending = row(shell, null, List.of(), actor, cultureRows);
                if (pending.cultureTests.isEmpty())
                    throw new IllegalArgumentException("MICROBIOLOGY_BENCH_SELECTION");
                selected.add(pending);
            } else if (cultureRows.isEmpty()) {
                selected.add(row(shell, null, List.of(), actor));
            } else {
                for (var culture : cultureRows)
                    selected.add(row(shell, culture, List.of(), actor));
            }
        }
        return selected;
    }

    private List<String> caseAttention(String caseId) {
        var base = new ArrayList<String>();
        var queued = incoming.forCase(caseId);
        if (queued.stream().anyMatch(i -> Set.of("WAITING", "FAILED").contains(i.getState())))
            base.add("INCOMING");
        if (queued.stream().anyMatch(i -> "NEEDS_AMENDMENT".equals(i.getState())))
            base.add("NEEDS_AMENDMENT");
        if (queued.stream().anyMatch(i -> "REFERRAL".equals(i.getSource()) && !"PLACED".equals(i.getState())))
            base.add("REFERRAL_RETURNED");
        var sourceIds = inoculations.getSources(caseId).stream().map(s -> s.getId()).toList();
        if (!sourceIds.isEmpty() && referrals.getWorkspaceReferrals(sourceIds).stream()
                .anyMatch(r -> r.getStatus() == org.openelisglobal.referral.valueholder.ReferralStatus.COMPLETED
                        && !Boolean.TRUE.equals(r.getReconciled()))
                && !base.contains("REFERRAL_RETURNED"))
            base.add("REFERRAL_RETURNED");
        if (!requirements.blockers(caseId).isEmpty())
            base.add("REQUIRED_FIELDS");
        return base;
    }

    private MicroBenchPageForm.Row row(MicroCaseShellForm c, MicroCultureForm culture, List<String> base,
            String actor) {
        return row(c, culture, base, actor, null);
    }

    private MicroBenchPageForm.Row row(MicroCaseShellForm c, MicroCultureForm culture, List<String> base, String actor,
            List<MicroCultureForm> existingCultures) {
        var r = new MicroBenchPageForm.Row();
        r.id = culture == null ? c.id : c.id + ":" + culture.id;
        r.caseId = c.id;
        r.cultureId = culture == null ? null : culture.id;
        r.accessionNumber = c.accessionNumber;
        r.patientName = c.siteName == null ? c.patientName
                : String.join(" \u00b7 ",
                        java.util.stream.Stream.of(c.siteName, c.siteCode).filter(Objects::nonNull).toList());
        r.labUnitId = c.labUnitId;
        r.labUnit = c.labUnit;
        r.specimenType = c.specimenType;
        r.priority = c.priority;
        r.stage = c.stage;
        r.culture = culture;
        r.attention.addAll(base);
        r.canWrite = access.hasLabUnitRole(actor, c.labUnitId, Constants.ROLE_RESULTS);
        var orderDetail = details.getByCaseId(c.id);
        r.origin = orderDetail == null ? null : orderDetail.getPatientOrigin();
        var shell = c;
        r.canWrite = shell.canWrite;
        var cultureAnalyses = analyses.getAnalyses(c.id).stream().filter(a -> !a.getSampleItem().isRejected())
                .filter(a -> "CULTURE".equals(a.getTest().getMicrobiologyCaseRole())
                        || analyses.getByCaseAndAnalysis(c.id, a.getId()).getCaseRole() == MicroCaseRole.CULTURE)
                .filter(a -> existingCultures == null || existingCultures.stream()
                        .noneMatch(row -> Objects.equals(row.sourceSampleItemId, a.getSampleItem().getId())))
                .toList();
        if (culture != null) {
            r.sampleItemId = culture.sourceSampleItemId;
            attention(r, culture);
        } else if (!cultureAnalyses.isEmpty()) {
            r.sampleItemId = cultureAnalyses.get(0).getSampleItem().getId();
        } else if (!shell.samples.isEmpty()) {
            r.sampleItemId = shell.samples.get(0).sampleItemId;
        }
        cultureAnalyses.stream().filter(a -> Objects.equals(r.sampleItemId, a.getSampleItem().getId())).findFirst()
                .ifPresent(a -> r.sampleTypeId = a.getSampleItem().getTypeOfSampleId());
        shell.samples.stream().filter(s -> Objects.equals(s.sampleItemId, r.sampleItemId)).findFirst().ifPresent(s -> {
            r.sampleTypeId = s.sampleTypeId;
            r.specimenType = s.specimenType;
            if (shell.samples.size() > 1 && (culture != null || existingCultures != null))
                r.specimenLabel = s.label;
        });
        if (culture != null && shell.samples.stream().noneMatch(s -> Objects.equals(s.sampleItemId, r.sampleItemId))) {
            r.specimenType = null;
            inoculations.getSources(c.id).stream().filter(s -> Objects.equals(s.getId(), r.sampleItemId)).findFirst()
                    .ifPresent(s -> {
                        r.sampleTypeId = s.getTypeOfSampleId();
                        r.specimenType = s.getTypeOfSample() == null ? null : s.getTypeOfSample().getDescription();
                    });
        }
        var testIds = new HashSet<String>();
        r.cultureTests = cultureAnalyses.stream().filter(a -> Objects.equals(r.sampleItemId, a.getSampleItem().getId()))
                .filter(a -> testIds.add(a.getTest().getId()))
                .map(a -> new IdValuePair(a.getTest().getId(), a.getTest().getName())).toList();
        return r;
    }

    private void attention(MicroBenchPageForm.Row r, MicroCultureForm c) {
        if (c.checkDue && !r.attention.contains("CHECK_DUE"))
            r.attention.add("CHECK_DUE");
        if (c.finalReadDue && !r.attention.contains("INCUBATION_COMPLETE"))
            r.attention.add("INCUBATION_COMPLETE");
        if (c.proposals.stream().anyMatch(p -> p.confirmedAt() == null) && !r.attention.contains("NEGATIVE_CONFIRM"))
            r.attention.add("NEGATIVE_CONFIRM");
        if (c.outcome == null || "GROWTH".equals(c.outcome))
            for (var time : Arrays.asList(c.nextCheck, c.incubationEnds))
                if (time != null && (r.dueAt == null || time.before(r.dueAt)))
                    r.dueAt = time;
    }

    public List<MicroBenchResultForm> apply(MicroBenchRequestForm request, String actor) {
        if (request == null || request.cases == null || request.cases.isEmpty() || request.cases.size() > 100
                || !List.of("NO_GROWTH", "INOCULATE", "EXTEND").contains(request.action == null ? "" : request.action))
            throw new IllegalArgumentException("MICROBIOLOGY_BENCH_SELECTION");
        Set<String> ids = new HashSet<>();
        for (var selection : request.cases)
            if (selection == null || selection.caseId == null || !ids.add(selection.caseId))
                throw new IllegalArgumentException("MICROBIOLOGY_BENCH_SELECTION");
        List<MicroBenchResultForm> replies = new ArrayList<>();
        for (var selection : request.cases) {
            try {
                replies.add(writes.apply(request, selection, actor));
            } catch (RuntimeException failure) {
                org.openelisglobal.common.log.LogEvent.logError(failure);
                var r = new MicroBenchResultForm();
                r.caseId = selection.caseId;
                r.error = failure instanceof org.springframework.security.access.AccessDeniedException
                        ? "MICROBIOLOGY_BENCH_ACCESS"
                        : failure instanceof MicroCaseLockedException ? "MICROBIOLOGY_BENCH_LOCKED"
                                : "MICROBIOLOGY_BENCH_INVALID";
                replies.add(r);
            }
        }
        return replies;
    }
}
