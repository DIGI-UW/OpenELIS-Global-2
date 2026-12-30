package org.openelisglobal.reports.action.implementation;

import java.math.BigDecimal;
import org.apache.commons.validator.GenericValidator;
import org.openelisglobal.common.util.StringUtil;
import org.openelisglobal.result.valueholder.Result;
import org.openelisglobal.resultlimits.valueholder.ResultLimit;
import org.openelisglobal.resultvalidation.util.ValidationSignals;
import org.openelisglobal.typeoftestresult.service.TypeOfTestResultServiceImpl;

/**
 * The patient report's Alert letters for the critical tier (OGC-1121). The
 * legacy letters B / E say only "below / above normal"; BB / EE say the value
 * is beyond an authored critical bound, the same rule Results Entry and
 * Validation flag with (see {@link ValidationSignals#isCritical}).
 */
public final class ResultAlertFlags {

    public static final String CRITICALLY_BELOW = "BB";
    public static final String CRITICALLY_ABOVE = "EE";
    public static final String BELOW = "B";
    public static final String ABOVE = "E";
    public static final String ABNORMAL = "*";

    private ResultAlertFlags() {
    }

    /** B or E against the normal range recorded with the result. */
    public static String normalLetter(Result result) {
        Double low = result.getMinNormal();
        Double high = result.getMaxNormal();
        if (low == null || high == null || (low == 0.0 && high == 0.0)) {
            return "";
        }
        return rangeLetter(result.getValue(), low, high, BELOW, ABOVE);
    }

    /** BB or EE only when the value is definitely beyond a critical bound. */
    public static String criticalLetter(ResultLimit limit, String value) {
        return limit == null ? ""
                : rangeLetter(value, limit.getLowCritical(), limit.getHighCritical(), CRITICALLY_BELOW,
                        CRITICALLY_ABOVE);
    }

    /**
     * A directional letter requires the entire interval to lie beyond the bound.
     * For a range of 10 to 20, &lt;10 is below, but &lt;=10 can include 10 and
     * &gt;9 can include normal values too.
     */
    private static String rangeLetter(String value, double low, double high, String below, String above) {
        if (GenericValidator.isBlankOrNull(value)) {
            return "";
        }
        String entered = value.trim();
        String numeric = StringUtil.getActualNumericValue(entered);
        if (entered.startsWith("<") || entered.startsWith(">")) {
            boolean less = entered.startsWith("<");
            double bound = less ? low : high;
            if (!Double.isFinite(bound)) {
                return "";
            }
            // Rounding the endpoint onto the bound can change whether the
            // interval includes a normal value.
            try {
                int comparison = new BigDecimal(numeric).compareTo(BigDecimal.valueOf(bound));
                if (comparison == 0 && entered.startsWith("=", 1)) {
                    return "";
                }
                if (less) {
                    return comparison <= 0 ? below : "";
                }
                return comparison >= 0 ? above : "";
            } catch (NumberFormatException e) {
                return "";
            }
        }
        double exact = Double.parseDouble(numeric);
        if (Double.isFinite(low) && exact < low) {
            return below;
        }
        return Double.isFinite(high) && exact > high ? above : "";
    }

    /**
     * The Alert letter for one component of a multi-component result, judged
     * against that component's own range: BB / EE beyond a critical bound, B / E
     * outside the normal bounds, * for a select-list answer other than the range's
     * normal choice, empty otherwise. Multi-component rows printed no letter at
     * all, so an N2 Ct of 33 against 22 - 32 read as unremarkable.
     */
    public static String componentLetter(ResultLimit limit, String resultType, String value) {
        if (limit == null || GenericValidator.isBlankOrNull(value)) {
            return "";
        }
        if (TypeOfTestResultServiceImpl.ResultType.isDictionaryVariant(resultType)) {
            return !GenericValidator.isBlankOrNull(limit.getDictionaryNormalId())
                    && !value.equals(limit.getDictionaryNormalId()) ? ABNORMAL : "";
        }
        if (!TypeOfTestResultServiceImpl.ResultType.NUMERIC.matches(resultType)) {
            return "";
        }
        String critical = criticalLetter(limit, value);
        return critical.isEmpty() ? rangeLetter(value, limit.getLowNormal(), limit.getHighNormal(), BELOW, ABOVE)
                : critical;
    }
}
