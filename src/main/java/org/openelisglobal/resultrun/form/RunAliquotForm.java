package org.openelisglobal.resultrun.form;

/**
 * The aliquot of a planned duplicate (OGC-1200 FR-I3): the sample it repeats,
 * when the duplicate was left for the technician to pick, and the volume to
 * take from that sample, left out when none is recorded or tracked.
 */
public record RunAliquotForm(String parentAnalysisId, String quantity) {
}
