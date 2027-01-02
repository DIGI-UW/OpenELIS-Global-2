package org.openelisglobal.qaevent.worker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.sql.Date;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.qaevent.form.NonConformingEventForm;
import org.openelisglobal.qaevent.service.NCEventService;
import org.openelisglobal.qaevent.service.NceActionLogService;
import org.openelisglobal.qaevent.valueholder.NceActionLog;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The completion date of a corrective action used to be read as dd/MM/yyyy
 * whatever the site's date format, so on a month-first site 12/25/2026 was
 * saved as 12 January 2028.
 */
public class NonConformingEventWorkerImplDateTest extends BaseWebContextSensitiveTest {

    private static final int EVENT_ID = 2;

    @Autowired
    private NonConformingEventWorker worker;

    @Autowired
    private NCEventService ncEventService;

    @Autowired
    private NceActionLogService nceActionLogService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/nc-event.xml");
    }

    @Test
    public void isoDateIsReadExactly() {
        assertEquals(Date.valueOf("2026-12-25"), NonConformingEventWorkerImpl.parseCompletionDate("2026-12-25"));
        assertEquals(Date.valueOf("2026-12-05"), NonConformingEventWorkerImpl.parseCompletionDate(" 2026-12-05 "));
    }

    @Test
    public void isoDateThatDoesNotExistIsNull() {
        assertNull(NonConformingEventWorkerImpl.parseCompletionDate("2026-02-30"));
    }

    @Test
    public void blankIsNull() {
        assertNull(NonConformingEventWorkerImpl.parseCompletionDate(null));
        assertNull(NonConformingEventWorkerImpl.parseCompletionDate(""));
        assertNull(NonConformingEventWorkerImpl.parseCompletionDate("  "));
    }

    @Test
    public void dateInTheSiteFormatIsReadInThatOrder() {
        Date expected = Date.valueOf("2026-12-05");
        String displayed = new SimpleDateFormat(DateUtil.getDateFormat()).format(expected);
        assertEquals(expected, NonConformingEventWorkerImpl.parseCompletionDate(displayed));
    }

    @Test
    public void dateInTheOtherOrderIsNotGuessed() {
        boolean dayFirst = DateUtil.getDateFormat().startsWith("dd");
        assertNull(NonConformingEventWorkerImpl.parseCompletionDate(dayFirst ? "12/25/2026" : "25/12/2026"));
    }

    @Test
    public void aTwoDigitYearOrTrailingTextIsRefused() {
        String displayed = new SimpleDateFormat(DateUtil.getDateFormat()).format(Date.valueOf("2026-12-05"));
        assertNull(NonConformingEventWorkerImpl.parseCompletionDate(displayed.substring(0, 6) + "26"));
        assertNull(NonConformingEventWorkerImpl.parseCompletionDate(displayed + "abc"));
    }

    @Test
    public void savingACorrectiveActionStoresTheDateOnTheEventAndTheNewActionLog() {
        NonConformingEventForm form = form("2026-12-25");
        NceActionLog actionLog = new NceActionLog();
        actionLog.setCorrectiveAction("Reprint the label");
        actionLog.setActionType("1");
        actionLog.setPersonResponsible("Alex");
        actionLog.setTurnAroundTime(5);
        List<NceActionLog> actionLogs = new ArrayList<>();
        actionLogs.add(actionLog);
        form.setActionLog(actionLogs);

        assertTrue(worker.updateCorrectiveAction(form));

        assertEquals(Date.valueOf("2026-12-25"), ncEventService.get(EVENT_ID).getDateCompleted());
        List<NceActionLog> saved = nceActionLogService.getNceActionLogByNceId(EVENT_ID);
        assertEquals(1, saved.size());
        assertEquals(Date.valueOf("2026-12-25"), saved.get(0).getDateCompleted());
    }

    @Test
    public void resolvingAnEventStoresTheDate() {
        assertTrue(worker.resolveNCEvent(form("2026-12-05")));

        assertEquals(Date.valueOf("2026-12-05"), ncEventService.get(EVENT_ID).getDateCompleted());
    }

    @Test
    public void answeringOnlyTheReviewYesKeepsTheSavedDate() {
        assertTrue(worker.updateCorrectiveAction(form("2026-12-26")));

        assertTrue(worker.resolveNCEvent(form("")));

        assertEquals("Completed", ncEventService.get(EVENT_ID).getStatus());
        assertEquals(Date.valueOf("2026-12-26"), ncEventService.get(EVENT_ID).getDateCompleted());
    }

    @Test
    public void answeringOnlyTheReviewNoKeepsTheSavedDate() {
        assertTrue(worker.updateCorrectiveAction(form("2026-12-26")));

        NonConformingEventForm reviewOnly = form("");
        reviewOnly.setEffective("No");
        assertTrue(worker.updateCorrectiveAction(reviewOnly));

        assertEquals(Date.valueOf("2026-12-26"), ncEventService.get(EVENT_ID).getDateCompleted());
    }

    private NonConformingEventForm form(String dateCompleted) {
        NonConformingEventForm form = new NonConformingEventForm();
        form.setId(String.valueOf(EVENT_ID));
        form.setDateCompleted(dateCompleted);
        form.setCurrentUserId("1");
        form.setEffective("Yes");
        return form;
    }
}
