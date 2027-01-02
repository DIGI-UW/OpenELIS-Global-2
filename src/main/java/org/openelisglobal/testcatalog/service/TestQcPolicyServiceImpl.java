package org.openelisglobal.testcatalog.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.resultrun.service.RunQcService;
import org.openelisglobal.testcatalog.dao.TestQcPolicyDAO;
import org.openelisglobal.testcatalog.valueholder.TestQcPolicy;
import org.openelisglobal.testcatalog.valueholder.TestQcTarget;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TestQcPolicyServiceImpl implements TestQcPolicyService {

    @Autowired
    private TestQcPolicyDAO policyDAO;
    @Autowired
    private TestQcTargetService targetService;
    @Lazy
    @Autowired
    private RunQcService runQcService;

    @Override
    @Transactional(readOnly = true)
    public TestQcPolicy policyOf(String testId) {
        return policiesOf(List.of(testId)).get(testId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, TestQcPolicy> policiesOf(Collection<String> testIds) {
        List<String> ids = testIds == null ? List.of()
                : testIds.stream().filter(StringUtils::isNumeric).distinct().toList();
        Map<String, TestQcPolicy> policies = new LinkedHashMap<>();
        ids.forEach(id -> policies.put(id, TestQcPolicy.none(id)));
        policyDAO.getByTestIds(ids.stream().map(Long::valueOf).toList())
                .forEach(stored -> policies.put(String.valueOf(stored.getId()), stored));
        return policies;
    }

    @Override
    @Transactional
    public List<TestQcTarget> saveSection(String testId, List<TestQcTarget> targets, TestQcPolicy policy,
            String sysUserId) {
        List<TestQcTarget> saved = targetService.saveTargetsForTest(testId, targets, sysUserId);
        if (policy != null && savePolicy(testId, policy, sysUserId)) {
            runQcService.refreshActiveRunsOfTest(testId, sysUserId);
        }
        return saved;
    }

    /**
     * Stores the policy and its placement rules; true when what a run is held to
     * differs from what the test had. Placement rules alone change no verdict: they
     * lay out the next batch. Neither does requiring the instrument (OGC-1015
     * FR-F3): it is checked when a result is saved.
     */
    private boolean savePolicy(String testId, TestQcPolicy wanted, String sysUserId) {
        TestQcPolicy stored = policyDAO.get(Long.valueOf(testId)).orElse(null);
        TestQcPolicy.WhenMissing whenMissing = wanted.getControlWhenMissing() == null ? TestQcPolicy.WhenMissing.WARN
                : wanted.getControlWhenMissing();
        TestQcPolicy current = stored == null ? TestQcPolicy.none(testId) : stored;
        boolean verdictChanged = !(current.isControlRequired() == wanted.isControlRequired()
                && current.getControlWhenMissing() == whenMissing
                && current.isBlankRequired() == wanted.isBlankRequired()
                && current.getBlankWhenMissing() == wanted.getBlankWhenMissing()
                && current.getBlankWhenFails() == wanted.getBlankWhenFails()
                && current.isDuplicateRequired() == wanted.isDuplicateRequired()
                && current.getDuplicateWhenMissing() == wanted.getDuplicateWhenMissing()
                && current.getDuplicateWhenFails() == wanted.getDuplicateWhenFails());
        boolean placementChanged = !samePlacement(current, wanted);
        boolean instrumentChanged = current.isInstrumentRequired() != wanted.isInstrumentRequired();
        if (!verdictChanged && !placementChanged && !instrumentChanged) {
            return false;
        }
        current.setPlaceBlanksStart(wanted.getPlaceBlanksStart());
        current.setPlaceBlankEvery(wanted.getPlaceBlankEvery());
        current.setPlaceControlsStart(wanted.getPlaceControlsStart());
        current.setPlaceControlsEnd(wanted.getPlaceControlsEnd());
        current.setPlaceControlEvery(wanted.getPlaceControlEvery());
        current.setPlaceControlEveryLevel(wanted.getPlaceControlEveryLevel());
        current.setPlaceDuplicateEvery(wanted.getPlaceDuplicateEvery());
        current.setPlaceDuplicatePick(wanted.getPlaceDuplicatePick() == null ? TestQcPolicy.DuplicatePick.EVERY_NTH
                : wanted.getPlaceDuplicatePick());
        saveFields(current, wanted, whenMissing, sysUserId, stored == null);
        return verdictChanged;
    }

    private static boolean samePlacement(TestQcPolicy a, TestQcPolicy b) {
        return a.getPlaceBlanksStart() == b.getPlaceBlanksStart()
                && Objects.equals(a.getPlaceBlankEvery(), b.getPlaceBlankEvery())
                && Objects.equals(a.getPlaceControlsStart(), b.getPlaceControlsStart())
                && Objects.equals(a.getPlaceControlsEnd(), b.getPlaceControlsEnd())
                && Objects.equals(a.getPlaceControlEvery(), b.getPlaceControlEvery())
                && Objects.equals(a.getPlaceControlEveryLevel(), b.getPlaceControlEveryLevel())
                && Objects.equals(a.getPlaceDuplicateEvery(), b.getPlaceDuplicateEvery())
                && (b.getPlaceDuplicatePick() == null ? TestQcPolicy.DuplicatePick.EVERY_NTH
                        : b.getPlaceDuplicatePick()) == a.getPlaceDuplicatePick();
    }

    private void saveFields(TestQcPolicy current, TestQcPolicy wanted, TestQcPolicy.WhenMissing whenMissing,
            String sysUserId, boolean isNew) {
        current.setControlRequired(wanted.isControlRequired());
        current.setControlWhenMissing(whenMissing);
        current.setBlankRequired(wanted.isBlankRequired());
        current.setBlankWhenMissing(wanted.getBlankWhenMissing());
        current.setBlankWhenFails(wanted.getBlankWhenFails());
        current.setDuplicateRequired(wanted.isDuplicateRequired());
        current.setDuplicateWhenMissing(wanted.getDuplicateWhenMissing());
        current.setDuplicateWhenFails(wanted.getDuplicateWhenFails());
        current.setInstrumentRequired(wanted.isInstrumentRequired());
        current.setSystemUserId(StringUtils.isNumeric(sysUserId) ? Integer.valueOf(sysUserId) : null);
        current.setSysUserId(sysUserId);
        if (isNew) {
            policyDAO.insert(current);
        } else {
            policyDAO.update(current);
        }
    }
}
