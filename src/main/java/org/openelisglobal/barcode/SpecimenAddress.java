package org.openelisglobal.barcode;

import java.util.Optional;
import java.util.function.Predicate;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.sample.valueholder.Sample;
import org.openelisglobal.sampleitem.valueholder.SampleItem;

/**
 * How one specimen label is addressed and coded. A sample item is
 * {@code labNo.sortOrder}; an aliquot, whose number is {@code {labNo}-{n}.{m}}
 * (OGC-1200 FR-I3, D-082), is {@code labNo.n.m}, so it prints its own barcode
 * and never the code of the item it was taken from, whose sort order it shares.
 */
public final class SpecimenAddress {

    /** The accession and what follows it: a sort order, or an aliquot's path. */
    public record Parts(String accession, String path) {

        public boolean namesAnAliquot() {
            return path != null && path.contains(".");
        }
    }

    private SpecimenAddress() {
    }

    /**
     * Whether a string is exactly the accession number of an order. The sample
     * lookup ignores whatever follows a dot, so without the comparison
     * {@code labNo.1} would pass for an accession and {@code labNo.1.1} would be
     * split at its last dot.
     */
    public static Predicate<String> accessionOf(SampleService sampleService) {
        return accession -> {
            Sample sample = sampleService.getSampleByAccessionNumber(accession);
            return sample != null && accession.equals(sample.getAccessionNumber());
        };
    }

    /**
     * Splits a label address at the dot that ends the accession. The last dot is
     * tried first, as for a plain {@code labNo.sortOrder}; when that leaves no
     * sample, the first dot is tried, which reads {@code labNo.n.m} as an aliquot.
     * Empty when neither names a sample.
     */
    public static Optional<Parts> split(String labNo, Predicate<String> isSample) {
        if (StringUtils.isBlank(labNo)) {
            return Optional.empty();
        }
        int last = labNo.lastIndexOf('.');
        if (last < 0) {
            return isSample.test(labNo) ? Optional.of(new Parts(labNo, null)) : Optional.empty();
        }
        if (isSample.test(labNo.substring(0, last))) {
            return Optional.of(new Parts(labNo.substring(0, last), labNo.substring(last + 1)));
        }
        int first = labNo.indexOf('.');
        if (first < last && isSample.test(labNo.substring(0, first))) {
            return Optional.of(new Parts(labNo.substring(0, first), labNo.substring(first + 1)));
        }
        return Optional.empty();
    }

    /**
     * Whether the item is an aliquot taken from a tube: it shares the tube's sort
     * order and is numbered {@code {tube}.{m}}. A microbiology isolate also has a
     * parent item, but its own sort order and number {@code {labNo}-{n}}, so it is
     * addressed and listed as an item of its own.
     */
    public static boolean isAliquot(SampleItem item) {
        return item.getParentSampleItem() != null && item.getExternalId() != null && item.getExternalId().contains(".");
    }

    /**
     * Whether the item is the one the path names: with no path every item; a sort
     * order names the item itself, not its aliquots; an aliquot's path names the
     * aliquot with that number.
     */
    public static boolean addresses(SampleItem item, Parts parts) {
        if (parts.path() == null) {
            return true;
        }
        if (parts.namesAnAliquot()) {
            return isAliquot(item) && (parts.accession() + "-" + parts.path()).equals(item.getExternalId());
        }
        return !isAliquot(item) && parts.path().equals(item.getSortOrder());
    }

    /**
     * The code a specimen label prints: {@code labNo.sortOrder}, or for an aliquot
     * numbered {@code {labNo}-{n}.{m}} the code {@code labNo.n.m}.
     */
    public static String codeOf(SampleItem item, String labNo) {
        String externalId = item.getExternalId();
        if (item.getParentSampleItem() != null && externalId != null && externalId.startsWith(labNo + "-")) {
            return labNo + "." + externalId.substring(labNo.length() + 1);
        }
        return labNo + "." + item.getSortOrder();
    }
}
