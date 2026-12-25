package org.openelisglobal.qaevent.worker;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.sql.Date;
import java.text.SimpleDateFormat;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.util.DateUtil;

/**
 * The completion date of a corrective action used to be read as dd/MM/yyyy
 * whatever the site's date format, so on a month-first site 12/25/2026 was
 * saved as 12 January 2028.
 */
public class NonConformingEventWorkerImplDateTest extends BaseWebContextSensitiveTest {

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
}
