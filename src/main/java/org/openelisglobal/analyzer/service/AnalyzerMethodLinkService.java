package org.openelisglobal.analyzer.service;

/**
 * Keeps the links between tests and analyzer methods in step with the
 * analyzers' mappings (#3481). Every change is audited under the actor.
 */
public interface AnalyzerMethodLinkService {

    /**
     * Makes the analyzer's links match its confirmed mapping in force: a test it
     * covers with its assay on gets a link to the method of its model, and a link
     * of its own that the mapping no longer covers goes to another analyzer of the
     * model that covers the test, or is removed with its range. Running it again
     * changes nothing. It leaves the links alone while the mapping in force is
     * missing or unconfirmed, or its model was never read.
     *
     * <p>
     * Throws AnalyzerRequestException when a change saved at the same time took the
     * same method or link; trying again then works.
     */
    void sync(String analyzerId, String actor);

    /** Gives up every link of an analyzer that is about to be deleted. */
    void release(String analyzerId, String actor);
}
