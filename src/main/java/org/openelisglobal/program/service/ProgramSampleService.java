package org.openelisglobal.program.service;

import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.program.valueholder.ProgramSample;

public interface ProgramSampleService extends BaseObjectService<ProgramSample, Integer> {
    ProgramSample getProgrammeSampleBySample(Integer sampleId, String programName);

    List<ProgramSample> getProgramSamplesByAccessionNumberOrProgramName(String filter);

    /**
     * The entries the Order Programs dashboard lists: every order's program entry,
     * or, given a filter, those whose lab number or program name contains it. An
     * immunohistochemistry case made by referring a pathology case is that case's
     * follow-up, not an entry of the order, and is left out.
     */
    List<ProgramSample> getOrderProgramEntries(String filter);

    /**
     * The orders filed under a program, each counted once, for the deactivate
     * confirmation. A referral's immunohistochemistry case shares its pathology
     * case's order and program, and does not add an order.
     */
    long countByProgramId(String programId);
}