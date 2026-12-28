package org.openelisglobal.labelpreset.dto;

/**
 * How a label's code prints as a Code 128 barcode on a label of a given size
 * (OGC-1445): the example code measured (a lab number in the site's format, or
 * a microbiology container code), the narrowest bar it prints with, the
 * narrowest bar a 203 dpi label printer prints reliably, and, for an order or
 * specimen label, the narrowest label that reaches it (null for a container
 * label, whose bars also depend on its height).
 */
public class Code128Fit {

    private final String code;
    private final float barWidthMm;
    private final float minimumBarWidthMm;
    private final Integer minimumWidthMm;

    public Code128Fit(String code, float barWidthMm, float minimumBarWidthMm, Integer minimumWidthMm) {
        this.code = code;
        this.barWidthMm = barWidthMm;
        this.minimumBarWidthMm = minimumBarWidthMm;
        this.minimumWidthMm = minimumWidthMm;
    }

    public String getCode() {
        return code;
    }

    public float getBarWidthMm() {
        return barWidthMm;
    }

    public float getMinimumBarWidthMm() {
        return minimumBarWidthMm;
    }

    public Integer getMinimumWidthMm() {
        return minimumWidthMm;
    }

    public boolean isFits() {
        return barWidthMm >= minimumBarWidthMm;
    }
}
