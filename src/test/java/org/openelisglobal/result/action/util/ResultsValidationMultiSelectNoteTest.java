package org.openelisglobal.result.action.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.analysis.service.AnalysisService;
import org.openelisglobal.analysis.valueholder.Analysis;
import org.openelisglobal.common.validator.BaseErrors;
import org.openelisglobal.result.service.ResultService;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.test.beanItems.TestResultItem;
import org.openelisglobal.testresult.valueholder.TestResult;
import org.springframework.validation.Errors;

@RunWith(MockitoJUnitRunner.class)
public class ResultsValidationMultiSelectNoteTest {

    private static final String REQUIRED_NOTE_ERROR = "error.requiredNote.missing";

    @Mock
    private ResultService resultService;
    @Mock
    private AnalysisService analysisService;

    @InjectMocks
    private ResultsValidation resultsValidation;

    private Analysis analysis;

    @Before
    public void setUp() {
        analysis = new Analysis();
        analysis.setId("42");
    }

    @Test
    public void validateRequiredNote_rejectsWhenMultiSelectOptionIsReplacedWithoutNote() {
        existingResults("10", "20");
        TestResultItem item = multiSelectItem("M", "{\"0\":\"10,30\"}", null);

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertTrue(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_rejectsWhenMultiSelectOptionIsAddedWithoutNote() {
        existingResults("10", "20");
        TestResultItem item = multiSelectItem("M", "{\"0\":\"10,20,30\"}", "");

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertTrue(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_rejectsWhenMultiSelectOptionIsRemovedWithoutNote() {
        existingResults("10", "20");
        TestResultItem item = multiSelectItem("M", "{\"0\":\"10\"}", null);

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertTrue(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_rejectsWhenDuplicateSubmittedOptionReplacesAnother() {
        existingResults("10", "20");
        TestResultItem item = multiSelectItem("M", "{\"0\":\"10,10\"}", null);

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertTrue(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_rejectsWhenCascadingMultiSelectChangesWithoutNote() {
        existingResults("10", "20");
        TestResultItem item = multiSelectItem("C", "{\"0\":\"10\",\"1\":\"30\"}", null);

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertTrue(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_allowsUnchangedMultiSelectWithoutNote() {
        existingResults("10", "20");
        TestResultItem item = multiSelectItem("M", "{\"0\":\"20, 10\"}", null);

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertFalse(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_allowsUnchangedCascadingSelectionWithAnEmptyGroup() {
        existingResults("10", "20");
        TestResultItem item = multiSelectItem("C", "{\"0\":\"10,20\",\"1\":\"\"}", null);

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertFalse(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_allowsChangedMultiSelectWhenNoteIsProvided() {
        TestResultItem item = multiSelectItem("M", "{\"0\":\"10,30\"}", "Corrected after repeat");

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertFalse(hasRequiredNoteError(errors));
    }

    @Test
    public void resultHasChanged_returnsFalseWhenNoPriorMultiSelectResultsExist() {
        when(analysisService.get("42")).thenReturn(analysis);
        when(analysisService.getResults(analysis)).thenReturn(Collections.emptyList());
        TestResultItem item = multiSelectItem("M", "{\"0\":\"10\"}", null);

        assertFalse(resultsValidation.resultHasChanged(item));
    }

    @Test
    public void validateRequiredNote_allowsAnUnchangedComponentNextToAnotherComponentsValue() {
        existingComponentResults(new String[] { "542", "antigen" }, new String[] { "1361", "grade" });
        TestResultItem item = multiSelectItem("M", "{\"0\":\"1361\"}", null);
        item.setTestResultComponentId("grade");

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertFalse(hasRequiredNoteError(errors));
    }

    @Test
    public void validateRequiredNote_rejectsAnOptionAddedToOneComponentWithoutNote() {
        existingComponentResults(new String[] { "542", "antigen" }, new String[] { "1361", "grade" });
        TestResultItem item = multiSelectItem("M", "{\"0\":\"1361,1360\"}", null);
        item.setTestResultComponentId("grade");

        Errors errors = new BaseErrors();
        resultsValidation.validateRequiredNote(item, errors);

        assertTrue(hasRequiredNoteError(errors));
    }

    private void existingResults(String... values) {
        when(analysisService.get("42")).thenReturn(analysis);
        List<Result> results = Arrays.stream(values).map(value -> {
            Result result = new Result();
            result.setValue(value);
            return result;
        }).toList();
        when(analysisService.getResults(analysis)).thenReturn(results);
    }

    private void existingComponentResults(String[]... valueAndComponent) {
        when(analysisService.get("42")).thenReturn(analysis);
        List<Result> results = Arrays.stream(valueAndComponent).map(pair -> {
            TestResult option = new TestResult();
            option.setComponentId(pair[1]);
            Result result = new Result();
            result.setValue(pair[0]);
            result.setTestResult(option);
            return result;
        }).toList();
        when(analysisService.getResults(analysis)).thenReturn(results);
    }

    private TestResultItem multiSelectItem(String resultType, String multiSelectJson, String note) {
        TestResultItem item = new TestResultItem();
        item.setAnalysisId("42");
        item.setResultId("99");
        item.setResultType(resultType);
        item.setMultiSelectResultValues(multiSelectJson);
        item.setNote(note);
        return item;
    }

    private boolean hasRequiredNoteError(Errors errors) {
        return errors.getAllErrors().stream().anyMatch(error -> REQUIRED_NOTE_ERROR.equals(error.getCode()));
    }
}
