package org.openelisglobal.notifications.service;

import java.util.List;
import org.openelisglobal.analysis.valueholder.Analysis;

/**
 * The in-app notices a STAT order raises (OGC-1506): one to the people who
 * enter results when the order is saved, one to the people who validate when
 * its results are entered.
 *
 * <p>
 * Each analysis goes to the active users who hold the role for that analysis's
 * own lab unit (or for every unit, or the administrator role), read from each
 * user's own lab unit roles. The signed-in user's session never decides who
 * else is told, so a lab unit chosen at login, or the authorities of a single
 * sign-on session, cannot widen or narrow the audience.
 */
public interface StatPriorityNotificationService {

    /**
     * Tells the Results users of each analysis's lab unit that a STAT order was
     * saved, naming the tests they work. Does nothing when the order is not STAT or
     * has no analyses yet.
     */
    void notifyStatOrder(String accessionNumber);

    /**
     * Tells the Validation users of each analysis's lab unit that results were
     * entered on a STAT order, naming the lab number and test of each. Analyses on
     * orders that are not STAT are left out.
     */
    void notifyStatResults(List<Analysis> newResultAnalyses);
}
