package org.openelisglobal.testmethod.service;

import java.math.BigDecimal;
import java.util.List;
import org.openelisglobal.common.service.BaseObjectService;
import org.openelisglobal.testmethod.valueholder.TestMethodRange;

/**
 * Reporting ranges per method on a test (#3481). Reading or saving ranges of an
 * unknown test throws NoSuchElementException.
 */
public interface TestMethodRangeService extends BaseObjectService<TestMethodRange, String> {

    class RangeValues {
        public BigDecimal low;
        public BigDecimal high;
        /** The test's own unit when the range names none. */
        public String units;
    }

    class RangeDto extends RangeValues {
        public String methodId;
        public String methodCode;
        public String methodName;
    }

    /** One row that applyToAll overwrote; before is null when it had no range. */
    class RangeChange {
        public String methodId;
        public String methodCode;
        public String methodName;
        public RangeValues before;
        public RangeValues after;
    }

    List<RangeDto> getRangesForTest(String testId);

    /**
     * Saves the range of a method allowed on the test: one linked to it, or the
     * manual method. Saving the same values again writes nothing. Throws
     * IllegalArgumentException for a bad range or a method that is not allowed.
     */
    RangeDto upsert(String testId, String methodId, BigDecimal low, BigDecimal high, String units, String sysUserId);

    /** Deletes a range; does nothing when there is none. */
    void clear(String testId, String methodId, String sysUserId);

    /**
     * Copies one method's range to every other method allowed on the test, and
     * returns the rows that changed.
     */
    List<RangeChange> applyToAll(String testId, String sourceMethodId, String sysUserId);
}
