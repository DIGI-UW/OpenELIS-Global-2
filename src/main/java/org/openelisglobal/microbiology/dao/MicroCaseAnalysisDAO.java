package org.openelisglobal.microbiology.dao;

import java.util.List;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.microbiology.valueholder.MicroCaseAnalysis;

public interface MicroCaseAnalysisDAO extends BaseDAO<MicroCaseAnalysis, String> {
    java.util.List<org.openelisglobal.analysis.valueholder.Analysis> getIssuedAnalysesForSample(String sampleId);

    List<org.openelisglobal.analysis.valueholder.Analysis> getAnalyses(String caseId);

    MicroCaseAnalysis getActiveByAnalysisId(String analysisId);

    boolean hasOwnership(String analysisId);

    List<MicroCaseAnalysis> getByCaseId(String caseId);

    MicroCaseAnalysis getByCaseAndAnalysis(String caseId, String analysisId);

    java.util.Map<String, String> getCultureOrderCaseIds(java.util.Collection<String> analysisIds);
}
