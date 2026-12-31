package org.openelisglobal.testReflex.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import jakarta.persistence.OptimisticLockException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.hibernate.StaleStateException;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analyte.service.AnalyteService;
import org.openelisglobal.analyte.valueholder.Analyte;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.testreflex.action.bean.ReflexRule;
import org.openelisglobal.testreflex.dao.ReflexRuleDAO;
import org.openelisglobal.testreflex.dao.TestReflexDAO;
import org.openelisglobal.testreflex.service.ReflexRuleViolation;
import org.openelisglobal.testreflex.service.TestReflexServiceImpl;
import org.openelisglobal.testreflex.valueholder.TestReflex;

/**
 * Two switches of one rule sent at once (OGC-1821). Both read the same version,
 * so only the first can write; the second fails as it writes, and it is refused
 * as a copy changed since it was read, as a stale switch is, instead of a bare
 * server error.
 */
@RunWith(MockitoJUnitRunner.class)
public class ReflexRuleSwitchRaceTest {

    private static final String NAME = "Race rule";

    @Mock
    private ReflexRuleDAO reflexRuleDAO;

    @Mock
    private TestReflexDAO baseObjectDAO;

    @Mock
    private AnalyteService analyteService;

    @InjectMocks
    private TestReflexServiceImpl service;

    private ReflexRule storedRule() {
        ReflexRule rule = new ReflexRule();
        rule.setId(7);
        rule.setRuleName(NAME);
        rule.setAnalyteId(70);
        rule.setConditions(new HashSet<>());
        rule.setActions(new HashSet<>());
        when(reflexRuleDAO.get(7)).thenReturn(Optional.of(rule));
        return rule;
    }

    private static LIMSRuntimeException lostRace() {
        return new LIMSRuntimeException("Error in ReflexRuleDAOImpl update",
                new OptimisticLockException("Row was updated or deleted by another transaction"));
    }

    private static void assertChangedSinceRead(ReflexRuleViolation refused) {
        assertEquals(TestReflexServiceImpl.CHANGED_SINCE_READ, refused.getMessageKey());
        assertEquals(Map.of("name", NAME), refused.getMessageArgs());
    }

    @Test
    public void aSwitchOffThatLosesTheRaceIsRefusedAsChangedSinceRead() {
        doThrow(lostRace()).when(reflexRuleDAO).update(any(ReflexRule.class));
        storedRule();

        assertChangedSinceRead(assertThrows(ReflexRuleViolation.class, () -> service.deactivateReflexRule("7", null)));
    }

    @Test
    public void aSwitchOffWhoseRowsTheOtherSwitchDeletedIsRefusedAsChangedSinceRead() {
        TestReflex row = new TestReflex();
        row.setId("700");
        when(baseObjectDAO.getTestReflexesOfRule(70, 7)).thenReturn(List.of(row));
        doThrow(new LIMSRuntimeException("Error in TestReflex delete",
                new StaleStateException("Batch update returned unexpected row count"))).when(baseObjectDAO).delete(row);
        storedRule();

        assertChangedSinceRead(assertThrows(ReflexRuleViolation.class, () -> service.deactivateReflexRule("7", null)));
    }

    @Test
    public void aSwitchOnThatLosesTheRaceIsRefusedAsChangedSinceRead() {
        Analyte analyte = new Analyte();
        analyte.setId("70");
        when(analyteService.get("70")).thenReturn(analyte);
        when(analyteService.update(analyte)).thenReturn(analyte);
        doThrow(lostRace()).when(reflexRuleDAO).update(any(ReflexRule.class));
        storedRule();

        assertChangedSinceRead(assertThrows(ReflexRuleViolation.class, () -> service.activateReflexRule("7", null)));
    }

    @Test
    public void anyOtherFailureOfASwitchIsLeftAsItWas() {
        LIMSRuntimeException other = new LIMSRuntimeException("Error in ReflexRuleDAOImpl update");
        doThrow(other).when(reflexRuleDAO).update(any(ReflexRule.class));
        storedRule();

        assertSame(other, assertThrows(LIMSRuntimeException.class, () -> service.deactivateReflexRule("7", null)));
    }
}
