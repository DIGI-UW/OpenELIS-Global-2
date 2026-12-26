package org.openelisglobal.notifications.service;

import java.util.List;
import org.openelisglobal.result.valueholder.Result;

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
     * entered on a STAT order, naming the lab number and test of each analysis
     * once. Only an analysis's first result tells them: an analysis that already
     * had a result with a value before these new ones, such as a test with several
     * parts saved one part at a time, is left out, and so are analyses on orders
     * that are not STAT.
     */
    void notifyStatResults(List<Result> newResults);
}
