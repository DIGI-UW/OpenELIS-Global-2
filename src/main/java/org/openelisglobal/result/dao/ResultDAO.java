/**
 * The contents of this file are subject to the Mozilla Public License Version 1.1 (the "License");
 * you may not use this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.mozilla.org/MPL/
 *
 * <p>Software distributed under the License is distributed on an "AS IS" basis, WITHOUT WARRANTY OF
 * ANY KIND, either express or implied. See the License for the specific language governing rights
 * and limitations under the License.
 *
 * <p>The Original Code is OpenELIS code.
 *
 * <p>Copyright (C) The Minnesota Department of Health. All Rights Reserved.
 */
package org.openelisglobal.result.dao;

import java.sql.Date;
import java.util.Collection;
import java.util.List;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.dao.BaseDAO;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testresult.valueholder.TestResult;

/**
 * @author diane benz
 *         <p>
 *         To change this generated comment edit the template variable
 *         "typecomment": Window>Preferences>Java>Templates. To enable and
 *         disable the creation of type comments go to
 *         Window>Preferences>Java>Code Generation.
 */
public interface ResultDAO extends BaseDAO<Result, String> {

    // public boolean insertData(Result result) throws LIMSRuntimeException;

    // public void deleteData(List results) throws LIMSRuntimeException;

    List<Result> getAllResults() throws LIMSRuntimeException;

    List<Result> getPageOfResults(int startingRecNo) throws LIMSRuntimeException;

    void getData(Result result) throws LIMSRuntimeException;

    // public void updateData(Result result) throws LIMSRuntimeException;

    Result getResultById(Result result) throws LIMSRuntimeException;

    void getResultByAnalysisAndAnalyte(Result result, Analysis analysis, TestAnalyte ta) throws LIMSRuntimeException;

    void getResultByTestResult(Result result, TestResult testResult) throws LIMSRuntimeException;

    List<Result> getResultsByAnalysis(Analysis analysis) throws LIMSRuntimeException;

    /**
     * The ids of the analysis's results an instrument stored from a run other than
     * these, that no other record refers to beyond their signatures and referral
     * results (OGC-1667).
     */
    List<String> getReplaceableInstrumentResultIds(String analysisId, Collection<Long> exceptRunIds);

    List<Result> getReportableResultsByAnalysis(Analysis analysis) throws LIMSRuntimeException;

    Result getResultForAnalyteInAnalysisSet(String analyteId, List<String> analysisIDList) throws LIMSRuntimeException;

    Result getResultForAnalyteAndSampleItem(String analyteId, String sampleItemId) throws LIMSRuntimeException;

    Result getResultById(String resultId) throws LIMSRuntimeException;

    // public void deleteData(Result result) throws LIMSRuntimeException;

    List<Result> getResultsForAnalysisIdList(List<String> analysisIdList) throws LIMSRuntimeException;

    /**
     * The results whose QC evaluation failed, on any analysis of the samples with
     * the given lab numbers, ordered by analysis.
     */
    List<Result> getFailedQcResultsForAccessionNumbers(List<String> accessionNumbers) throws LIMSRuntimeException;

    List<Result> getResultsForTestAndSample(String sampleId, String testId);

    List<Result> getResultsForSample(Sample sample) throws LIMSRuntimeException;

    List<Result> getChildResults(String resultId) throws LIMSRuntimeException;

    Result getResultByFhirUuid(String fhirUuid) throws LIMSRuntimeException;

    List<Result> getResultsForTestInDateRange(String testId, Date startDate, Date endDate) throws LIMSRuntimeException;

    List<Result> getResultsForPanelInDateRange(String panelId, Date lowDate, Date highDate) throws LIMSRuntimeException;

    List<Result> getResultsForTestSectionInDateRange(String testSectionId, Date lowDate, Date highDate)
            throws LIMSRuntimeException;

    List<Result> getResultsByPatientUuid(String patientUuid) throws LIMSRuntimeException;

    /**
     * The value stored for the result, read without flushing the changes the caller
     * is about to save; null when the row does not exist.
     */
    String getStoredValue(String resultId);
}
