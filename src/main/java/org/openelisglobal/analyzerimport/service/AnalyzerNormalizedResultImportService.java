package org.openelisglobal.analyzerimport.service;

import org.hl7.fhir.r4.model.Bundle;

public interface AnalyzerNormalizedResultImportService {

    AnalyzerNormalizedResultImportSummary importBundle(Bundle bundle, String actor, String certificateSha256);

    int recoverHeldMappingResults(String analyzerId, String actor);
}
