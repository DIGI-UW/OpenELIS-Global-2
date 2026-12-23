package org.openelisglobal.program.service;

import java.util.List;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.program.dao.ProgramSampleDAO;
import org.openelisglobal.program.valueholder.ProgramSample;
import org.openelisglobal.program.valueholder.immunohistochemistry.ImmunohistochemistrySample;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProgramSampleServiceImpl extends AuditableBaseObjectServiceImpl<ProgramSample, Integer>
        implements ProgramSampleService {
    @Autowired
    protected ProgramSampleDAO baseObjectDAO;

    ProgramSampleServiceImpl() {
        super(ProgramSample.class);
        this.auditTrailLog = true;
    }

    @Override
    protected ProgramSampleDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    @Override
    public ProgramSample getProgrammeSampleBySample(Integer sampleId, String programName) {
        return getBaseObjectDAO().getProgrammeSampleBySample(sampleId, programName);
    }

    @Override
    public List<ProgramSample> getProgramSamplesByAccessionNumberOrProgramName(String filter) {
        return getBaseObjectDAO().getProgramSamplesByAccessionNumberOrProgramName(filter);
    }

    @Override
    @Transactional(readOnly = true)
    public List<ProgramSample> getOrderProgramEntries(String filter) {
        List<ProgramSample> entries = filter == null || filter.isEmpty() ? getAll()
                : getBaseObjectDAO().getProgramSamplesByAccessionNumberOrProgramName(filter);
        return entries.stream().filter(entry -> !isReferralFollowUp(entry)).toList();
    }

    /**
     * An immunohistochemistry case made by referring a pathology case, which the
     * referral flags as referred.
     */
    private static boolean isReferralFollowUp(ProgramSample entry) {
        return entry instanceof ImmunohistochemistrySample ihc && Boolean.TRUE.equals(ihc.getReffered());
    }

    @Override
    public long countByProgramId(String programId) {
        return getBaseObjectDAO().countByProgramId(programId);
    }
}