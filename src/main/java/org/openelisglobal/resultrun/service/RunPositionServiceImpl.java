package org.openelisglobal.resultrun.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.barcode.SpecimenAddress;
import org.openelisglobal.common.services.IStatusService;
import org.openelisglobal.common.services.StatusService.AnalysisStatus;
import org.openelisglobal.common.util.BoundedDecimal;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.qc.service.QCResultService;
import org.openelisglobal.qc.valueholder.QCResult;
import org.openelisglobal.resultrun.dao.QcLayoutDAO;
import org.openelisglobal.resultrun.dao.ResultRunDAO;
import org.openelisglobal.resultrun.dao.ResultRunEventDAO;
import org.openelisglobal.resultrun.dao.ResultRunPositionDAO;
import org.openelisglobal.resultrun.dao.ResultRunQcItemDAO;
import org.openelisglobal.resultrun.form.RunAliquotForm;
import org.openelisglobal.resultrun.form.RunPositionForm;
import org.openelisglobal.resultrun.form.RunPositionLine;
import org.openelisglobal.resultrun.valueholder.QcLayout;
import org.openelisglobal.resultrun.valueholder.ResultRun;
import org.openelisglobal.resultrun.valueholder.ResultRunEvent;
import org.openelisglobal.resultrun.valueholder.ResultRunPosition;
import org.openelisglobal.resultrun.valueholder.ResultRunQcItem;
import org.openelisglobal.resultrun.valueholder.ResultRunSource;
import org.openelisglobal.resultrun.valueholder.RunPositionKind;
import org.openelisglobal.resultrun.valueholder.RunQcItemKind;
import org.openelisglobal.sampleitem.service.SampleItemService;
import org.openelisglobal.sampleitem.service.SampleManagementService;
import org.openelisglobal.sampleitem.valueholder.SampleItem;
import org.openelisglobal.test.service.TestServiceImpl;
import org.openelisglobal.testcatalog.service.TestQcPolicyService;
import org.openelisglobal.testcatalog.valueholder.TestQcPolicy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RunPositionServiceImpl implements RunPositionService {

    private static final Set<String> EDIT_EVENTS = Set.of(ResultRunEvent.POSITION_MOVED, ResultRunEvent.POSITION_ADDED,
            ResultRunEvent.POSITION_REMOVED);
    private static final Set<String> LEVELS = Set.of("LOW", "NORMAL", "HIGH");

    @Autowired
    private ResultRunPositionDAO positionDAO;
    @Autowired
    private ResultRunDAO resultRunDAO;
    @Autowired
    private ResultRunEventDAO resultRunEventDAO;
    @Autowired
    private ResultRunQcItemDAO qcItemDAO;
    @Autowired
    private QcLayoutDAO qcLayoutDAO;
    @Lazy
    @Autowired
    private QCResultService qcResultService;
    @Lazy
    @Autowired
    private TestQcPolicyService testQcPolicyService;
    @Lazy
    @Autowired
    private IStatusService statusService;
    @Lazy
    @Autowired
    private AnalysisService analysisService;
    @Lazy
    @Autowired
    private SampleItemService sampleItemService;
    @Lazy
    @Autowired
    private SampleManagementService sampleManagementService;

    @Override
    @Transactional
    public void planWorkplanRun(ResultRun run, String sysUserId) {
        if (run == null || run.getId() == null || run.getSource() != ResultRunSource.WORKPLAN) {
            return;
        }
        List<String[]> samples = positionDAO.getBatchSamples(run.getId(),
                statusService.getStatusID(AnalysisStatus.Canceled));
        List<ResultRunPosition> existing = positionDAO.getPositions(run.getId());
        if (!existing.isEmpty() && isWorked(run.getId(), existing)) {
            reconcile(run.getId(), existing, samples);
            return;
        }
        positionDAO.deletePositions(run.getId());
        Long layoutId = qcLayoutDAO.getLayoutIdOfRun(run.getId());
        Optional<QcLayout> layout = layoutId == null ? Optional.empty() : qcLayoutDAO.getWithDetails(layoutId);
        List<ResultRunPosition> planned = layout.isPresent() ? layByLayout(run.getId(), samples, layout.get())
                : lay(run.getId(), samples);
        for (ResultRunPosition position : planned) {
            position.setSysUserId(sysUserId);
            positionDAO.insert(position);
        }
        if (layout.isPresent() && existing.isEmpty() && !planned.isEmpty()) {
            log(run.getId(), ResultRunEvent.LAYOUT_APPLIED, planned.get(0).getTestId(),
                    layout.get().getName() + ": " + planned.size() + " positions", sysUserId);
        }
    }

    /**
     * FR-I6: the batch laid out by its QC layout instead of the placement rules. A
     * planned blank or control is of the batch's test; a duplicate is of its
     * sample's test.
     */
    private List<ResultRunPosition> layByLayout(Long runId, List<String[]> samples, QcLayout layout) {
        if (samples.isEmpty()) {
            return List.of();
        }
        Map<String, String> testOf = new HashMap<>();
        samples.forEach(sample -> testOf.put(sample[0], sample[1]));
        String batchTest = samples.get(0)[1];
        List<QcLayoutPlanner.Slot> slots = layout.getSlots().stream()
                .map(slot -> new QcLayoutPlanner.Slot(slot.getSlot(), slot.getKind(), slot.getControlLevel(),
                        slot.getDuplicateOfSlot()))
                .toList();
        List<QcPlacementPlanner.Planned> plan = QcLayoutPlanner.plan(layout.getCapacity(), slots,
                samples.stream().map(sample -> sample[0]).toList());
        List<ResultRunPosition> positions = new ArrayList<>();
        for (QcPlacementPlanner.Planned planned : plan) {
            String testId = switch (planned.kind()) {
            case SAMPLE -> testOf.get(planned.analysisId());
            case DUPLICATE -> testOf.getOrDefault(planned.parentAnalysisId(), batchTest);
            default -> batchTest;
            };
            positions.add(positionOf(runId, testId, planned, positions.size() + 1));
        }
        return positions;
    }

    private boolean isWorked(Long runId, List<ResultRunPosition> positions) {
        return positions.stream().anyMatch(position -> position.isFilled() || position.getAliquotSampleItemId() != null)
                || resultRunEventDAO.getEvents(runId).stream()
                        .anyMatch(event -> EDIT_EVENTS.contains(event.getEvent()));
    }

    /**
     * The run's samples grouped by test in the order the tests first appear, each
     * test's samples laid out by its rules. Nothing is planned when no test of the
     * batch has rules.
     */
    private List<ResultRunPosition> lay(Long runId, List<String[]> samples) {
        Map<String, List<String>> byTest = new LinkedHashMap<>();
        for (String[] sample : samples) {
            byTest.computeIfAbsent(sample[1], test -> new ArrayList<>()).add(sample[0]);
        }
        Map<String, TestQcPolicy> policies = testQcPolicyService.policiesOf(byTest.keySet());
        Map<String, QcPlacementPlanner.Rules> rules = new HashMap<>();
        byTest.keySet().forEach(testId -> rules.put(testId, rulesOf(policies.get(testId))));
        if (rules.values().stream().allMatch(QcPlacementPlanner.Rules::isEmpty)) {
            return List.of();
        }
        List<ResultRunPosition> positions = new ArrayList<>();
        for (Map.Entry<String, List<String>> test : byTest.entrySet()) {
            List<QcPlacementPlanner.Planned> plan = rules.get(test.getKey()).isEmpty()
                    ? test.getValue().stream()
                            .map(id -> new QcPlacementPlanner.Planned(RunPositionKind.SAMPLE, id, null, null)).toList()
                    : QcPlacementPlanner.plan(rules.get(test.getKey()), test.getValue());
            for (QcPlacementPlanner.Planned planned : plan) {
                positions.add(positionOf(runId, test.getKey(), planned, positions.size() + 1));
            }
        }
        return positions;
    }

    /** The placement rules a policy holds. */
    static QcPlacementPlanner.Rules rulesOf(TestQcPolicy policy) {
        if (policy == null) {
            return new QcPlacementPlanner.Rules(0, null, List.of(), List.of(), null, null, null, false);
        }
        return new QcPlacementPlanner.Rules(policy.getPlaceBlanksStart(), policy.getPlaceBlankEvery(),
                TestQcPolicy.levelsOf(policy.getPlaceControlsStart()),
                TestQcPolicy.levelsOf(policy.getPlaceControlsEnd()), policy.getPlaceControlEvery(),
                policy.getPlaceControlEveryLevel(), policy.getPlaceDuplicateEvery(),
                policy.getPlaceDuplicatePick() == TestQcPolicy.DuplicatePick.TECHNICIAN);
    }

    private static ResultRunPosition positionOf(Long runId, String testId, QcPlacementPlanner.Planned planned,
            int place) {
        ResultRunPosition position = new ResultRunPosition();
        position.setRunId(runId);
        position.setPosition(place);
        position.setKind(planned.kind());
        position.setTestId(testId);
        position.setAnalysisId(planned.analysisId());
        position.setControlLevel(planned.controlLevel());
        position.setParentAnalysisId(planned.parentAnalysisId());
        return position;
    }

    /**
     * A worked run keeps its positions: samples that left the batch go, new ones
     * are placed last, and the places are numbered again from 1.
     */
    private void reconcile(Long runId, List<ResultRunPosition> existing, List<String[]> samples) {
        Set<String> inBatch = new HashSet<>();
        samples.forEach(sample -> inBatch.add(sample[0]));
        Set<String> placed = new HashSet<>();
        List<ResultRunPosition> kept = new ArrayList<>();
        for (ResultRunPosition position : existing) {
            if (position.getKind() == RunPositionKind.SAMPLE && !inBatch.contains(position.getAnalysisId())) {
                positionDAO.delete(position);
                continue;
            }
            if (position.getKind() == RunPositionKind.SAMPLE) {
                placed.add(position.getAnalysisId());
            }
            kept.add(position);
        }
        for (String[] sample : samples) {
            if (!placed.contains(sample[0])) {
                ResultRunPosition added = positionOf(runId, sample[1],
                        new QcPlacementPlanner.Planned(RunPositionKind.SAMPLE, sample[0], null, null), 0);
                positionDAO.insert(added);
                kept.add(added);
            }
        }
        renumber(kept);
    }

    private void renumber(List<ResultRunPosition> ordered) {
        for (int i = 0; i < ordered.size(); i++) {
            ResultRunPosition position = ordered.get(i);
            if (position.getPosition() != i + 1) {
                position.setPosition(i + 1);
                positionDAO.update(position);
            }
        }
    }

    @Override
    @Transactional(readOnly = true)
    public List<RunPositionLine> positionsOf(Long runId) {
        List<ResultRunPosition> positions = positionDAO.getPositions(runId);
        if (positions.isEmpty()) {
            return List.of();
        }
        Set<String> analysisIds = new HashSet<>();
        Set<String> testIds = new HashSet<>();
        for (ResultRunPosition position : positions) {
            testIds.add(position.getTestId());
            Optional.ofNullable(position.getAnalysisId()).ifPresent(analysisIds::add);
            Optional.ofNullable(position.getParentAnalysisId()).ifPresent(analysisIds::add);
        }
        Map<String, String> accessions = accessionsOf(analysisIds);
        Map<String, TestQcPolicy> policies = testQcPolicyService.policiesOf(testIds);
        Map<Long, ResultRunQcItem> items = new HashMap<>();
        qcItemDAO.getItems(List.of(runId)).forEach(item -> items.put(item.getId(), item));
        Map<String, String> names = new HashMap<>();
        List<RunPositionLine> lines = new ArrayList<>();
        for (ResultRunPosition position : positions) {
            SampleItem aliquot = position.getAliquotSampleItemId() == null ? null
                    : sampleItemService.get(position.getAliquotSampleItemId());
            String accession = aliquot == null || aliquot.getSample() == null ? null
                    : aliquot.getSample().getAccessionNumber();
            lines.add(new RunPositionLine(position.getId(), position.getPosition(), position.getKind().name(),
                    position.getTestId(),
                    names.computeIfAbsent(position.getTestId(), TestServiceImpl::getUserLocalizedTestName),
                    position.getAnalysisId(), accessions.get(position.getAnalysisId()), position.getControlLevel(),
                    position.getParentAnalysisId(), accessions.get(position.getParentAnalysisId()), position.isFilled(),
                    outcomeOf(position, items), isRequired(position, policies),
                    aliquot == null ? null : aliquot.getExternalId(),
                    accession == null ? null : SpecimenAddress.codeOf(aliquot, accession)));
        }
        return lines;
    }

    private Map<String, String> accessionsOf(Collection<String> analysisIds) {
        Map<String, String> accessions = new HashMap<>();
        if (analysisIds.isEmpty()) {
            return accessions;
        }
        for (Analysis analysis : analysisService.getAnalysesByIdsWithDetails(new ArrayList<>(analysisIds))) {
            if (analysis.getSampleItem() != null && analysis.getSampleItem().getSample() != null) {
                accessions.put(analysis.getId(), analysis.getSampleItem().getSample().getAccessionNumber());
            }
        }
        return accessions;
    }

    private String outcomeOf(ResultRunPosition position, Map<Long, ResultRunQcItem> items) {
        if (position.getQcItemId() != null) {
            ResultRunQcItem item = items.get(position.getQcItemId());
            return item == null || item.getEvaluation() == null ? null : item.getEvaluation().name();
        }
        if (position.getQcResultId() != null) {
            QCResult control = qcResultService.get(position.getQcResultId());
            return control == null || control.getRunVerdict() == null ? null : control.getRunVerdict().name();
        }
        return null;
    }

    private static boolean isRequired(ResultRunPosition position, Map<String, TestQcPolicy> policies) {
        TestQcPolicy policy = policies.get(position.getTestId());
        if (policy == null) {
            return false;
        }
        return switch (position.getKind()) {
        case BLANK -> policy.isBlankRequired();
        case CONTROL -> policy.isControlRequired();
        case DUPLICATE -> policy.isDuplicateRequired();
        default -> false;
        };
    }

    @Override
    @Transactional(readOnly = true)
    public List<String> inPositionOrder(Long runId, List<String> analysisIds) {
        Map<String, Integer> place = new HashMap<>();
        for (ResultRunPosition position : positionDAO.getPositions(runId)) {
            if (position.getKind() == RunPositionKind.SAMPLE) {
                place.put(position.getAnalysisId(), position.getPosition());
            }
        }
        if (place.isEmpty()) {
            return analysisIds;
        }
        List<String> ordered = new ArrayList<>(analysisIds);
        ordered.sort(Comparator.comparing(id -> place.getOrDefault(id, Integer.MAX_VALUE)));
        return ordered;
    }

    @Override
    @Transactional
    public List<RunPositionLine> move(Long runId, Long positionId, int toPosition, String sysUserId) {
        activeRun(runId);
        List<ResultRunPosition> positions = new ArrayList<>(positionDAO.getPositions(runId));
        ResultRunPosition moved = find(positions, positionId);
        int from = moved.getPosition();
        int to = Math.max(1, Math.min(toPosition, positions.size()));
        if (from != to) {
            positions.remove(moved);
            positions.add(to - 1, moved);
            renumber(positions);
            log(runId, ResultRunEvent.POSITION_MOVED, moved.getTestId(), describe(moved) + " " + from + " to " + to,
                    sysUserId);
        }
        return positionsOf(runId);
    }

    @Override
    @Transactional
    public List<RunPositionLine> add(Long runId, RunPositionForm form, String sysUserId) {
        activeRun(runId);
        RunPositionKind kind = kindOf(form == null ? null : form.kind());
        List<ResultRunPosition> positions = new ArrayList<>(positionDAO.getPositions(runId));
        Set<String> runTests = new HashSet<>();
        Set<String> testSamples = new HashSet<>();
        for (ResultRunPosition position : positions) {
            runTests.add(position.getTestId());
            if (position.getKind() == RunPositionKind.SAMPLE && Objects.equals(position.getTestId(), form.testId())) {
                testSamples.add(position.getAnalysisId());
            }
        }
        if (form.testId() == null || !runTests.contains(form.testId())) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionTest"));
        }
        String level = StringUtils.trimToNull(form.controlLevel());
        if (kind == RunPositionKind.CONTROL && (level == null || !LEVELS.contains(level))) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionLevel"));
        }
        String parent = StringUtils.trimToNull(form.parentAnalysisId());
        if (kind == RunPositionKind.DUPLICATE && parent != null && !testSamples.contains(parent)) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionParent"));
        }
        ResultRunPosition added = positionOf(runId, form.testId(), new QcPlacementPlanner.Planned(kind, null,
                kind == RunPositionKind.CONTROL ? level : null, kind == RunPositionKind.DUPLICATE ? parent : null),
                positions.size() + 1);
        added.setSysUserId(sysUserId);
        positionDAO.insert(added);
        int to = form.position() == null ? positions.size() + 1
                : Math.max(1, Math.min(form.position(), positions.size() + 1));
        positions.add(to - 1, added);
        renumber(positions);
        log(runId, ResultRunEvent.POSITION_ADDED, added.getTestId(), describe(added) + " at " + to, sysUserId);
        return positionsOf(runId);
    }

    @Override
    @Transactional
    public List<RunPositionLine> remove(Long runId, Long positionId, String sysUserId) {
        activeRun(runId);
        List<ResultRunPosition> positions = new ArrayList<>(positionDAO.getPositions(runId));
        ResultRunPosition removed = find(positions, positionId);
        if (removed.getKind() == RunPositionKind.SAMPLE) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionSample"));
        }
        if (removed.isFilled()) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionFilled"));
        }
        if (removed.getAliquotSampleItemId() != null) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionAliquoted"));
        }
        positions.remove(removed);
        positionDAO.delete(removed);
        renumber(positions);
        log(runId, ResultRunEvent.POSITION_REMOVED, removed.getTestId(),
                describe(removed) + " from " + removed.getPosition(), sysUserId);
        return positionsOf(runId);
    }

    @Override
    @Transactional
    public List<RunPositionLine> makeAliquot(Long runId, Long positionId, RunAliquotForm form, String sysUserId) {
        activeRun(runId);
        List<ResultRunPosition> positions = positionDAO.getPositions(runId);
        ResultRunPosition duplicate = find(positions, positionId);
        if (duplicate.getKind() != RunPositionKind.DUPLICATE) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotKind"));
        }
        if (duplicate.getAliquotSampleItemId() != null) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotMade"));
        }
        String parent = duplicate.getParentAnalysisId();
        if (parent == null) {
            parent = StringUtils.trimToNull(form == null ? null : form.parentAnalysisId());
            Set<String> testSamples = new HashSet<>();
            positions.stream()
                    .filter(position -> position.getKind() == RunPositionKind.SAMPLE
                            && Objects.equals(position.getTestId(), duplicate.getTestId()))
                    .forEach(position -> testSamples.add(position.getAnalysisId()));
            if (parent == null || !testSamples.contains(parent)) {
                throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotParent"));
            }
        }
        Analysis parentAnalysis = analysisService.get(parent);
        SampleItem parentItem = parentAnalysis == null ? null : parentAnalysis.getSampleItem();
        if (parentItem == null) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotParent"));
        }
        BigDecimal quantity = volumeOf(form == null ? null : form.quantity(), parentItem);
        SampleItem aliquot = sampleManagementService.createQcAliquot(parentItem.getId(), quantity, sysUserId);
        duplicate.setParentAnalysisId(parent);
        duplicate.setAliquotSampleItemId(aliquot.getId());
        duplicate.setSysUserId(sysUserId);
        positionDAO.update(duplicate);
        log(runId, ResultRunEvent.ALIQUOT_MADE, duplicate.getTestId(),
                describe(duplicate) + ": " + aliquot.getExternalId()
                        + (quantity == null ? "" : " (" + quantity.stripTrailingZeros().toPlainString() + ")"),
                sysUserId);
        return positionsOf(runId);
    }

    /**
     * The volume to take for the aliquot: none when the form leaves it out, else a
     * number above zero that the parent has left.
     */
    private static BigDecimal volumeOf(String given, SampleItem parentItem) {
        String text = StringUtils.trimToNull(given);
        if (text == null) {
            return null;
        }
        BigDecimal quantity;
        try {
            quantity = new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotVolume"));
        }
        if (quantity.signum() <= 0 || !BoundedDecimal.isBounded(quantity)) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotVolume"));
        }
        BigDecimal left = parentItem.getEffectiveRemainingQuantity();
        if (left == null) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotNoVolume"));
        }
        if (left.compareTo(quantity) < 0) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.aliquotTooMuch",
                    new String[] { left.stripTrailingZeros().toPlainString() }));
        }
        return quantity;
    }

    @Override
    @Transactional
    public void fillItem(ResultRunQcItem item) {
        if (item == null || item.getRunId() == null || item.getId() == null) {
            return;
        }
        RunPositionKind kind = item.getKind() == RunQcItemKind.BLANK ? RunPositionKind.BLANK
                : RunPositionKind.DUPLICATE;
        List<ResultRunPosition> open = positionDAO.getPositions(item.getRunId()).stream()
                .filter(position -> position.getKind() == kind && !position.isFilled()
                        && Objects.equals(position.getTestId(), item.getTestId()))
                .toList();
        Optional<ResultRunPosition> target = kind == RunPositionKind.BLANK ? open.stream().findFirst()
                : open.stream()
                        .filter(position -> Objects.equals(position.getParentAnalysisId(), item.getParentAnalysisId()))
                        .findFirst()
                        .or(() -> open.stream().filter(position -> position.getParentAnalysisId() == null).findFirst());
        target.ifPresent(position -> {
            position.setQcItemId(item.getId());
            if (kind == RunPositionKind.DUPLICATE) {
                position.setParentAnalysisId(item.getParentAnalysisId());
            }
            position.setSysUserId(item.getSysUserId());
            positionDAO.update(position);
        });
    }

    @Override
    @Transactional
    public void fillControl(Long runId, QCResult control, String level) {
        if (runId == null || control == null || control.getId() == null || StringUtils.isBlank(level)) {
            return;
        }
        String wanted = level.trim().toUpperCase(Locale.ROOT);
        positionDAO.getPositions(runId).stream()
                .filter(position -> position.getKind() == RunPositionKind.CONTROL && !position.isFilled()
                        && Objects.equals(position.getTestId(), control.getTestId())
                        && wanted.equals(position.getControlLevel()))
                .findFirst().ifPresent(position -> {
                    position.setQcResultId(control.getId());
                    positionDAO.update(position);
                });
    }

    private void activeRun(Long runId) {
        ResultRun run = resultRunDAO.get(runId).orElse(null);
        if (run == null || run.getState() == null || !run.getState().isActive()) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionClosed"));
        }
    }

    private static ResultRunPosition find(List<ResultRunPosition> positions, Long positionId) {
        return positions.stream().filter(position -> position.getId().equals(positionId)).findFirst().orElseThrow(
                () -> new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionNotFound")));
    }

    private static RunPositionKind kindOf(String kind) {
        try {
            RunPositionKind parsed = RunPositionKind.valueOf(StringUtils.trimToEmpty(kind).toUpperCase(Locale.ROOT));
            if (parsed.isQc()) {
                return parsed;
            }
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionKind"));
        }
        throw new IllegalArgumentException(MessageUtil.getMessage("run.refusal.positionKind"));
    }

    private static String describe(ResultRunPosition position) {
        return switch (position.getKind()) {
        case SAMPLE -> "SAMPLE " + position.getAnalysisId();
        case CONTROL -> "CONTROL " + position.getControlLevel();
        case DUPLICATE ->
            "DUPLICATE" + (position.getParentAnalysisId() == null ? "" : " of " + position.getParentAnalysisId());
        default -> position.getKind().name();
        };
    }

    private void log(Long runId, String eventName, String testId, String detail, String sysUserId) {
        ResultRunEvent event = new ResultRunEvent();
        event.setRunId(runId);
        event.setEvent(eventName);
        event.setTestId(testId);
        event.setDetail(StringUtils.left(detail, 255));
        event.setActorId(sysUserId);
        event.setOccurredAt(new Timestamp(System.currentTimeMillis()));
        event.setSysUserId(sysUserId);
        resultRunEventDAO.insert(event);
    }
}
