/*
 * The contents of this file are subject to the Mozilla Public License
 * Version 1.1 (the "License"); you may not use this file except in
 * compliance with the License. You may obtain a copy of the License at
 * http://www.mozilla.org/MPL/
 *
 * Software distributed under the License is distributed on an "AS IS"
 * basis, WITHOUT WARRANTY OF ANY KIND, either express or implied. See the
 * License for the specific language governing rights and limitations under
 * the License.
 *
 * The Original Code is OpenELIS code.
 *
 * Copyright (C) ITECH, University of Washington, Seattle WA.  All Rights Reserved.
 */

package org.openelisglobal.common.services;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.validator.GenericValidator;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;
import org.json.simple.parser.ParseException;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.log.LogEvent;
import org.openelisglobal.common.services.serviceBeans.ResultSaveBean;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.referral.service.ReferralResultService;
import org.openelisglobal.referral.valueholder.ReferralResult;
import org.openelisglobal.result.action.util.ResultUtil;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.service.ResultSignatureService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.result.valueholder.ResultSignature;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.testanalyte.valueholder.TestAnalyte;
import org.openelisglobal.testresult.service.TestResultService;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Service;

@Service
@Scope("prototype")
@DependsOn({ "springContext" })
public class ResultSaveService {
    private static ResultService resultService = SpringContext.getBean(ResultService.class);
    private static TestResultService testResultService = SpringContext.getBean(TestResultService.class);
    private static ResultSignatureService resultSigService = SpringContext.getBean(ResultSignatureService.class);
    private static ReferralResultService referralResultService = SpringContext.getBean(ReferralResultService.class);

    private Analysis analysis;
    private String currentUserId;
    private boolean updatedResult = false;

    public ResultSaveService() {
    }

    public ResultSaveService(Analysis analysis, String currentUserId) {
        this.analysis = analysis;
        this.currentUserId = currentUserId;
    }

    public void setAnalysis(Analysis analysis) {
        this.analysis = analysis;
    }

    public void setCurrentUserId(String currentUserId) {
        this.currentUserId = currentUserId;
    }

    public List<Result> createResultsFromTestResultItem(ResultSaveBean serviceBean, List<Result> deletableResults) {
        List<Result> results = new ArrayList<>();
        boolean isQualifiedResult = serviceBean.isHasQualifiedResult();

        if (TypeOfTestResultServiceImpl.ResultType.MULTISELECT.matches(serviceBean.getResultType())
                || TypeOfTestResultServiceImpl.ResultType.CASCADING_MULTISELECT.matches(serviceBean.getResultType())) {

            if (!GenericValidator.isBlankOrNull(serviceBean.getMultiSelectResultValues())) {
                JSONParser parser = new JSONParser();
                try {
                    JSONObject jsonResult = (JSONObject) parser.parse(serviceBean.getMultiSelectResultValues());

                    // Only this item's own multiselect selections may be reconciled
                    // (and leftovers deleted). A multi-component analysis also holds
                    // the other components' results — deleting those here orphans
                    // their rows mid-save and their own update then fails.
                    RuleResultScope scope = SpringContext.getBean(RuleResultScope.class);
                    String componentId = serviceBean.getTestResultComponentId() != null
                            ? serviceBean.getTestResultComponentId()
                            : scope.primaryComponentId(serviceBean.getTestId());
                    List<Result> existingResults = new ArrayList<>();
                    for (Result existingResult : resultService.getResultsByAnalysis(analysis)) {
                        if (TypeOfTestResultServiceImpl.ResultType.isMultiSelectVariant(existingResult.getResultType())
                                && java.util.Objects.equals(scope.componentIdOf(existingResult), componentId)) {
                            existingResults.add(existingResult);
                        }
                    }
                    for (Object key : jsonResult.keySet()) {
                        getResultsForMultiSelect(results, existingResults, serviceBean, (String) key,
                                (String) jsonResult.get(key), isQualifiedResult);
                    }
                    deletableResults.addAll(existingResults);
                } catch (ParseException e) {
                    LogEvent.logDebug(e);
                }
            }

        } else {
            Result result = new Result();
            Result qualifiedResult = null;

            boolean newResult = GenericValidator.isBlankOrNull(serviceBean.getResultId());

            if (!newResult) {
                result.setId(serviceBean.getResultId());
                resultService.getData(result);

                if (!GenericValidator.isBlankOrNull(serviceBean.getQualifiedResultId())) {
                    qualifiedResult = new Result();
                    qualifiedResult.setId(serviceBean.getQualifiedResultId());
                    resultService.getData(qualifiedResult);
                } else if (isQualifiedResult) {
                    qualifiedResult = getQuantifiedResult(serviceBean, result);
                }
            }

            if (TypeOfTestResultServiceImpl.ResultType.DICTIONARY.matches(serviceBean.getResultType())
                    || isQualifiedResult) {
                setTestResultsForDictionaryResult(serviceBean.getTestId(), serviceBean.getResultValue(),
                        serviceBean.getTestResultComponentId(), result);
            } else {
                List<TestResult> testResultList = testResultService.getActiveTestResultsByTest(serviceBean.getTestId());
                // Multi-component tests post one bean per component; bind the result
                // to that component's test_result row so it stays attributable to
                // its component. Single-component tests keep the historic
                // first-row assumption.
                TestResult boundTestResult = null;
                if (!GenericValidator.isBlankOrNull(serviceBean.getTestResultComponentId())) {
                    for (TestResult testResult : testResultList) {
                        if (serviceBean.getTestResultComponentId().equals(testResult.getComponentId())) {
                            boundTestResult = testResult;
                            break;
                        }
                    }
                }
                if (boundTestResult != null) {
                    result.setTestResult(boundTestResult);
                } else if (result.getTestResult() == null && !testResultList.isEmpty()) {
                    result.setTestResult(testResultList.get(0));
                }
            }

            if (newResult) {
                setNewResultValues(serviceBean, result);
                if (isQualifiedResult) {
                    qualifiedResult = getQuantifiedResult(serviceBean, result);
                }
            } else if (result.getMinNormal() == null && result.getMaxNormal() == null) {
                result.setMinNormal(serviceBean.getLowerNormalRange());
                result.setMaxNormal(serviceBean.getUpperNormalRange());
                if (result.getReportingDecimalPlaces() < 0 && serviceBean.getReportingDecimalPlaces() >= 0) {
                    result.setReportingDecimalPlaces(serviceBean.getReportingDecimalPlaces());
                }
            }

            setAnalyteForResult(result);
            setStandardResultValues(serviceBean.getResultValue(), serviceBean.getRawResultValue(), result);
            result.setExpandedUncertainty(serviceBean.getExpandedUncertainty());
            result.setCoverageFactor(
                    serviceBean.getExpandedUncertainty() != null ? serviceBean.getCoverageFactor() : null);
            results.add(result);

            if (isQualifiedResult) {
                setStandardResultValues(serviceBean.getQualifiedResultValue(), qualifiedResult);
                results.add(qualifiedResult);
            } else if (qualifiedResult != null) { // covers the case where user
                // made change from qualified to
                // non-qualified
                setStandardResultValues("", qualifiedResult);
                results.add(qualifiedResult);
            }
        }

        sortDeletableResults(deletableResults);

        if (!deletableResults.isEmpty()) {
            updatedResult = true;
        }
        return results;
    }

    private void getResultsForMultiSelect(List<Result> results, List<Result> existingResults,
            ResultSaveBean serviceBean, String key, String value, boolean isQualifiedResult) {
        int groupingKey = Integer.parseInt(key);
        String[] multiResults = value.split(",");

        /*
         * We will go through all of selections made by the user and compare them to the
         * selections already in the DB. If a match is found then it will be removed
         * from the DB list and we will go on to the next selection made by the user. If
         * a match is not found then a new result will be created.
         */
        for (String resultAsString : multiResults) {
            Result existingResultFromDB = null;
            for (Result existingResult : existingResults) {
                if (resultAsString.equals(existingResult.getValue()) && existingResult.getGrouping() == groupingKey) {
                    existingResultFromDB = existingResult;
                    break;
                }
            }

            if (existingResultFromDB != null) {
                existingResults.remove(existingResultFromDB);
                continue;
            }

            Result result = new Result();

            setTestResultsForDictionaryResult(serviceBean.getTestId(), resultAsString,
                    serviceBean.getTestResultComponentId(), result);
            setNewResultValues(serviceBean, result);
            setAnalyteForResult(result);
            setStandardResultValues(resultAsString, result);
            result.setSortOrder(getResultSortOrder(result.getValue(), serviceBean.getTestResultComponentId()));
            result.setGrouping(groupingKey);

            results.add(result);
        }

        /*
         * A quantifiable result may or may not be in the DB
         */
        if (isQualifiedResult) {
            // cases that it is in DB
            if (!existingResults.isEmpty() && serviceBean.getQualifiedResultId() != null) {
                List<Result> removableResults = new ArrayList<>();
                for (Result existingResult : existingResults) {
                    if (serviceBean.getQualifiedResultId().equals(existingResult.getId())) {
                        removableResults.add(existingResult);
                        setStandardResultValues(serviceBean.getQualifiedResultValue(), existingResult);
                        results.add(existingResult);
                    }
                }
                existingResults.removeAll(removableResults);
                // case this is a new quantified result
            } else {
                String[] quantifiableResults = serviceBean.getQualifiedDictionaryId()
                        .substring(1, serviceBean.getQualifiedDictionaryId().length() - 1).split(",");
                for (String quantifiableResultId : quantifiableResults) {
                    for (Result selectedResult : results) {
                        if (selectedResult.getValue().equals(quantifiableResultId)) {
                            Result quantifiedResult = getQuantifiedResult(serviceBean, selectedResult);
                            setStandardResultValues(serviceBean.getQualifiedResultValue(), quantifiedResult);
                            results.add(quantifiedResult);
                            break;
                        }
                    }
                }
            }
        }

        for (Result result : existingResults) {
            result.setSysUserId(currentUserId);
        }
    }

    /**
     * Binds the result to the option row of the component it was entered on. A
     * multi-component test can offer the same dictionary entry on several
     * components, and a lookup by test and value alone filed the value on whichever
     * component's row came first (OGC-1186). Rows without a component are legacy
     * rows and keep the test-wide match.
     */
    private TestResult setTestResultsForDictionaryResult(String testId, String dictValue, String componentId,
            Result result) {
        TestResult testResult = testResultService.getTestResultsByTestAndDictonaryResult(testId, dictValue,
                componentId);

        if (testResult != null) {
            result.setTestResult(testResult);
        }

        return testResult;
    }

    private void setNewResultValues(ResultSaveBean serviceBean, Result result) {
        result.setAnalysis(analysis);
        result.setIsReportable(serviceBean.getReportable());
        result.setResultType(serviceBean.getResultType());
        result.setMinNormal(serviceBean.getLowerNormalRange());
        result.setMaxNormal(serviceBean.getUpperNormalRange());
        if (serviceBean.getReportingDecimalPlaces() < 0) {
            result.clearReportingDecimalPlaces();
        } else {
            result.setReportingDecimalPlaces(serviceBean.getReportingDecimalPlaces());
        }
    }

    private void setAnalyteForResult(Result result) {
        TestAnalyte testAnalyte = ResultUtil.getTestAnalyteForResult(result);

        if (testAnalyte != null) {
            result.setAnalyte(testAnalyte.getAnalyte());
        }
    }

    private void setStandardResultValues(String incoming, Result result) {
        setStandardResultValues(incoming, null, result);
    }

    private void setStandardResultValues(String incoming, String postedMeasurement, Result result) {
        String value = valueToStore(incoming, postedMeasurement, result.getEnteredValue(), result.getResultType(),
                result.getReportingDecimalPlaces());
        if (!(GenericValidator.isBlankOrNull(value) || GenericValidator.isBlankOrNull(result.getEnteredValue()))
                && !isSameValue(value, result)) {
            updatedResult = true;
        }
        result.setValue(value);
        result.setSysUserId(currentUserId);
        result.setSortOrder("0");
        result.setValidatedDate(null);
    }

    private boolean isSameValue(String value, Result result) {
        return isSameValue(value, result.getEnteredValue(), result.getResultType());
    }

    /**
     * A numeric result rewritten in another scientific notation, or with equivalent
     * trailing zeros ("1.2" as "1.20"), is the same result, so it must not book a
     * correction against a report that has already gone out.
     */
    static boolean isSameValue(String value, String enteredValue, String resultType) {
        String entered = StringUtil.blankIfNull(enteredValue);
        String incoming = StringUtil.blankIfNull(value);
        if ("N".equals(resultType)) {
            String normalizedIncoming = StringUtil.normalizeScientificNotation(incoming.trim());
            String normalizedEntered = StringUtil.normalizeScientificNotation(entered.trim());
            if (normalizedIncoming.equals(normalizedEntered)) {
                return true;
            }
            try {
                return new BigDecimal(normalizedIncoming).compareTo(new BigDecimal(normalizedEntered)) == 0;
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return incoming.equals(entered);
    }

    /**
     * The value to store for a result saved with {@code incoming}. A numeric result
     * is served to its clients rounded to its decimal places, while the stored
     * value is what was measured (OGC-1544). A client that posts a row back
     * unchanged sends that rounded form, which used to replace the measurement: 0.9
     * on a 0-decimal test became 1 when only a note was edited (OGC-1569). The
     * rounded form of the stored value is therefore read as "unchanged" and the
     * stored value is kept, unless the client says it holds another measurement:
     * {@code postedMeasurement} is the unrounded value the client sends with the
     * row, which a page that edits from the measurement sets to what was typed. Any
     * other value is what the user entered and is stored.
     */
    static String valueToStore(String incoming, String postedMeasurement, String enteredValue, String resultType,
            int decimalPlaces) {
        if (!"N".equals(resultType) || GenericValidator.isBlankOrNull(incoming)
                || GenericValidator.isBlankOrNull(enteredValue) || isSameValue(incoming, enteredValue, resultType)) {
            return incoming;
        }
        if (!GenericValidator.isBlankOrNull(postedMeasurement)
                && !isSameValue(postedMeasurement, enteredValue, resultType)) {
            return incoming;
        }
        String entered = enteredValue.trim();
        String served = StringUtil.roundToPlaces(entered, decimalPlaces);
        return incoming.trim().equals(served == null ? null : served.trim()) ? enteredValue : incoming;
    }

    private String getResultSortOrder(String resultValue, String componentId) {
        TestResult testResult = testResultService.getTestResultsByTestAndDictonaryResult(analysis.getTest().getId(),
                resultValue, componentId);
        return testResult == null ? "0" : testResult.getSortOrder();
    }

    private Result getQuantifiedResult(ResultSaveBean serviceBean, Result parentResult) {
        Result qualifiedResult = new Result();
        setNewResultValues(serviceBean, qualifiedResult);
        setAnalyteForResult(parentResult);
        qualifiedResult.setResultType("A");
        qualifiedResult.setParentResult(parentResult);
        return qualifiedResult;
    }

    public boolean isUpdatedResult() {
        return updatedResult;
    }

    static void sortDeletableResults(List<Result> deletableResults) {
        if (deletableResults == null || deletableResults.size() < 2) {
            return;
        }
        Map<String, Result> byId = new HashMap<>();
        Set<Result> listed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Result result : deletableResults) {
            if (result != null && result.getId() != null) {
                byId.put(result.getId(), result);
            }
            listed.add(result);
        }
        IdentityHashMap<Result, Integer> depths = new IdentityHashMap<>();
        for (Result result : deletableResults) {
            depths.put(result, computeParentDepth(result, byId, listed));
        }
        deletableResults.sort((o1, o2) -> Integer.compare(depths.getOrDefault(o2, 0), depths.getOrDefault(o1, 0)));
    }

    /**
     * The number of ancestors a result has among the results being deleted. The
     * walk stops at a parent that is not being deleted: its order does not matter,
     * and outside a session reading its own parent would load a lazy proxy.
     */
    private static int computeParentDepth(Result result, Map<String, Result> byId, Set<Result> listed) {
        int depth = 0;
        Set<Result> visitedRefs = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<String> visitedIds = new HashSet<>();
        Result current = result;
        while (current != null && visitedRefs.add(current)) {
            if (current.getId() != null && !visitedIds.add(current.getId())) {
                break;
            }
            Result parent = current.getParentResult();
            if (parent == null) {
                break;
            }
            depth++;
            if (parent.getId() != null && byId.containsKey(parent.getId())) {
                current = byId.get(parent.getId());
            } else if (listed.contains(parent)) {
                current = parent;
            } else {
                current = null;
            }
        }
        return depth;
    }

    public static void removeDeletedResultsInTransaction(List<Result> deletableResults, String currentUserId) {
        for (Result result : deletableResults) {
            List<ResultSignature> signatures = resultSigService.getResultSignaturesByResult(result);
            List<ReferralResult> referrals = referralResultService.getReferralsByResultId(result.getId());

            for (ResultSignature signature : signatures) {
                signature.setSysUserId(currentUserId);
            }

            resultSigService.deleteAll(signatures);

            for (ReferralResult referral : referrals) {
                referral.setSysUserId(currentUserId);
                referralResultService.delete(referral);
            }

            result.setSysUserId(currentUserId);
            resultService.delete(result);
        }
    }
}