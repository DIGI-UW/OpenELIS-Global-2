package org.openelisglobal.testreflex.service;

import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.valueholder.TestReflex;
import org.openelisglobal.testresult.valueholder.TestResult;

public interface TestReflexService extends BaseObjectService<TestReflex, String> {
    void getData(TestReflex testReflex);

    List<TestReflex> getPageOfTestReflexs(int startingRecNo);

    List<TestReflex> getTestReflexesByTestResult(TestResult testResult);

    List<TestReflex> getTestReflexsByTestAndFlag(String testId, String flag);

    Integer getTotalTestReflexCount();

    List<TestReflex> getAllTestReflexs();

    boolean isReflexedTest(Analysis analysis);

    List<TestReflex> getFlaggedTestReflexesByTestResult(TestResult testResult, String flag);

    List<TestReflex> getTestReflexesByTestResultAndTestAnalyte(TestResult testResult, TestAnalyte testAnalyte);

    List<TestReflex> getTestReflexsByTestResultAnalyteTest(String testResultId, String analyteId, String testId);

    List<TestReflex> getTestReflexsByAnalyteAndTest(String analyteId, String testId);

    /**
     * Validate a reflex rule before saving it via the REST API. Throws
     * {@link ReflexRuleViolation} with a message key and arguments on failure.
     */
    void validateRule(ReflexRule reflexRule);

    /**
     * Saves a new rule, or a stored one from the version the caller read
     * (OGC-1821). A rule with an id that names no stored rule, or that carries no
     * version or an older one, is refused with {@link ReflexRuleViolation}
     * {@code reflex.error.changedSinceRead}, since saving it would insert a copy or
     * undo a newer save. A save clears the reflex rows of the stored rule's
     * conditions as well as those it is sent, so a condition taken off the rule
     * stops firing.
     */
    void saveOrUpdateReflexRule(ReflexRule reflexRule);

    /**
     * Deletes those of the given conditions and actions that no rule holds once
     * pending changes are written (OGC-1821): rows taken off a rule were kept as
     * rows of no rule that nothing reads. A caller that hands a rule new sets of
     * conditions and actions passes the ids of the sets it replaced.
     */
    void deleteRowsOfNoRule(Collection<Integer> conditionIds, Collection<Integer> actionIds);

    List<ReflexRule> getAllReflexRules();

    /**
     * Flip the rule's Active flag to {@code false}. Returns {@code true} when a
     * rule with the given id existed and was updated; {@code false} when no such
     * rule was found.
     */
    boolean deactivateReflexRule(String id);

    /**
     * Flip the rule's Active flag to {@code true}. Returns {@code true} when a rule
     * with the given id existed and was updated; {@code false} when no such rule
     * was found.
     */
    boolean activateReflexRule(String id);

    /**
     * {@link #deactivateReflexRule(String)} by a page that read the rule at
     * {@code readVersion} (OGC-1821). A rule saved or switched since then is
     * refused with {@link ReflexRuleViolation}
     * {@code reflex.error.changedSinceRead}, so the page does not take the newer
     * version for its older conditions and actions. A null version is not checked.
     */
    boolean deactivateReflexRule(String id, Timestamp readVersion);

    /**
     * {@link #activateReflexRule(String)} by a page that read the rule at
     * {@code readVersion}, checked as
     * {@link #deactivateReflexRule(String, Timestamp)} checks it.
     */
    boolean activateReflexRule(String id, Timestamp readVersion);

    ReflexRule getReflexRuleByAnalyteId(String analyteId);

    /**
     * Whether the rule that owns this executable row is switched on right now.
     *
     * <p>
     * Deactivating a rule is meant to delete its rows and reactivating to write
     * them back, so row presence looks like the switch — but saving a rule rebuilds
     * its rows whatever its state, so a deactivated rule can keep a full set of
     * them and go on firing. The flag on the rule is the switch, and it is asked at
     * execution because it can change between the row being written and the next
     * result arriving.
     *
     * <p>
     * A row with no rule behind it — a reflex seeded before the rule builder
     * existed, or one the user-choice path constructs in memory — has no flag to
     * consult and is treated as active, which is how it behaves today.
     */
    boolean isReflexRuleActive(TestReflex reflex);

    List<TestReflex> getTestReflexsByTestAnalyteId(String testAnalyteId);

    List<TestReflex> getTestReflexsByTestId(String testId);
}
