package org.openelisglobal.clinicalfinding.bean;

import java.util.List;

/**
 * OGC-1686: one page of a clinical findings search, and how many matched in
 * all.
 */
public record ClinicalFindingPage(List<ClinicalFindingMatch> matches, int total) {
}
