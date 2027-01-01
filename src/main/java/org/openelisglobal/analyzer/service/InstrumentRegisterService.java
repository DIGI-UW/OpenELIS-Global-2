package org.openelisglobal.analyzer.service;

import java.util.List;
import java.util.Map;
import org.openelisglobal.analyzer.form.InstrumentDetailsRequest;

/**
 * The register of every instrument the lab uses, connected or not (OGC-1015
 * FR-A1 to FR-A5). A connected analyzer is created through its setup; this
 * service adds the instruments that do not send results and describes every
 * instrument.
 */
public interface InstrumentRegisterService {

    /** The INSTRUMENT_KIND dictionary category. */
    String KIND_CATEGORY = "INSTRUMENT_KIND";

    /** The kind an instrument with no kind reads as. */
    String ANALYZER_KIND_CODE = "ANALYZER";

    /** Every kind, active or not, in sort order. */
    List<InstrumentKindOption> kinds();

    /** Every instrument's description, by analyzer id. */
    Map<String, InstrumentDetails> detailsByAnalyzerId();

    /**
     * Registers an instrument that does not send results. Name, kind and the tests
     * it is used for are required; the name is not used by another instrument in
     * use, and a serial number is not used by another instrument of the same kind.
     */
    InstrumentDetails createNotConnected(InstrumentDetailsRequest request, String actor);

    /**
     * Changes an instrument's description. For a connected analyzer only the kind
     * and the descriptive fields change; its name, lab units and tests follow its
     * setup.
     */
    InstrumentDetails updateDetails(String analyzerId, InstrumentDetailsRequest request, String actor);

    /**
     * Refuses a name, and a serial number of the same kind, that another instrument
     * in use already has, under the register's lock. Restoring a retired instrument
     * and renaming an analyzer in its setup call it, as adding and editing an
     * instrument do.
     *
     * @param serialNumber null when only the name is checked
     */
    void requireFreeInRegister(String analyzerId, String name, String serialNumber, String kindId);
}
