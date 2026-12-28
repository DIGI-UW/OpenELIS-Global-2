package org.openelisglobal.microbiology.service;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class MicroSurveillancePopulationTest {
    @Test
    public void aTaggedPurposeIsInTheWhonetDatasetUnlessTheExportLeavesTaggedPurposesOut() {
        assertTrue(MicroSurveillancePopulation.whonetIncluded("INCLUDE_TAGGED", false, false, false, false, true));
        assertFalse(MicroSurveillancePopulation.whonetIncluded("INCLUDE_TAGGED", false, false, false, false, false));
    }

    @Test
    public void whonetRequiresExplicitEnvironmentalScreeningAndSurveyChoices() {
        assertTrue(MicroSurveillancePopulation.whonetIncluded("INCLUDE", false, false, false, false, true));
        assertFalse(MicroSurveillancePopulation.whonetIncluded("SCREENING", false, false, false, false, true));
        assertTrue(MicroSurveillancePopulation.whonetIncluded("SCREENING", false, false, true, false, true));
        assertFalse(MicroSurveillancePopulation.whonetIncluded("SURVEY", false, false, true, false, true));
        assertTrue(MicroSurveillancePopulation.whonetIncluded("SURVEY", false, false, false, true, true));
        assertFalse(MicroSurveillancePopulation.whonetIncluded("EXCLUDE", false, true, true, true, true));
        assertFalse(MicroSurveillancePopulation.whonetIncluded("INCLUDE", true, false, false, false, true));
        assertTrue(MicroSurveillancePopulation.whonetIncluded("INCLUDE", true, true, false, false, true));
    }

    @Test
    public void clinicalPopulationsNeverIncludeEnvironmentalOrExternalResults() {
        assertTrue(MicroSurveillancePopulation.clinicalSurveillance("DIAGNOSTIC", false, false));
        assertFalse(MicroSurveillancePopulation.clinicalSurveillance("DIAGNOSTIC", true, false));
        assertFalse(MicroSurveillancePopulation.clinicalSurveillance("DIAGNOSTIC", false, true));
        assertFalse(MicroSurveillancePopulation.clinicalSurveillance("TREATMENT_FOLLOW_UP", false, false));
    }

    @Test
    public void noCultureAndContaminatedTbAreExcludedButReceivedIsolatesCount() {
        assertTrue(MicroSurveillancePopulation.excludedCulture("Bacterial", List.of(), false));
        assertTrue(MicroSurveillancePopulation.excludedCulture("TB", List.of("CONTAMINATED"), false));
        assertFalse(MicroSurveillancePopulation.excludedCulture("Bacterial", List.of("CONTAMINATED"), false));
        assertFalse(MicroSurveillancePopulation.excludedCulture("Bacterial", List.of(), true));
    }
}
