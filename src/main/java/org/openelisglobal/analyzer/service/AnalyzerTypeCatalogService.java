package org.openelisglobal.analyzer.service;

public interface AnalyzerTypeCatalogService {

    AnalyzerTypeCatalogView getCatalog();

    AnalyzerTypeCatalogView getCatalog(String bridgeId);

    AnalyzerTypeCatalogView.TypeSummary getType(String profileId, int revision, String bridgeId);
}
