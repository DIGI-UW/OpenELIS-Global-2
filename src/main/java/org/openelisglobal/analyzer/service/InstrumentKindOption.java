package org.openelisglobal.analyzer.service;

/**
 * An entry of the INSTRUMENT_KIND dictionary category: its id, stable code and
 * label in the user's language.
 */
public record InstrumentKindOption(String id, String code, String label, boolean active) {
}
