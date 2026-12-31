package org.openelisglobal.compliance.service;

import java.util.List;

/**
 * One sample of an environmental order as its report lists it under "Sample
 * type and tests requested" (OGC-1757): the tests ordered on it, each named
 * once, whether or not they have a result yet.
 *
 * @param sampleNumber the sample's position on the order
 * @param sampleType   the sample type
 * @param tests        the names of the tests requested, in order
 */
public record EnvironmentalReportSample(String sampleNumber, String sampleType, List<String> tests) {
}
