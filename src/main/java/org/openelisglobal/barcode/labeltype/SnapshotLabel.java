package org.openelisglobal.barcode.labeltype;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.openelisglobal.barcode.BarcodeLabelMaker;
import org.openelisglobal.barcode.LabelField;
import org.openelisglobal.labelpreset.valueholder.LabelFieldKey;
import org.openelisglobal.labelpreset.valueholder.PresetSnapshotDto;

/**
 * Hermetic {@link Label} rendered exclusively from a frozen
 * {@link PresetSnapshotDto} (OGC-285 M6, reprint path). This is the AC-20
 * enforcement point: dimensions, fields and barcode symbology are read from the
 * snapshot captured at order-save time and NOTHING is re-fetched from
 * {@code label_preset} / {@code test_label_preset_link} at reprint.
 *
 * <p>
 * Deliberately does NOT extend {@link OrderLabel}/{@link SpecimenLabel}: those
 * constructors read {@code Property.ORDER_LABEL_BARCODE_WIDTH/HEIGHT} from
 * global config and ignore the preset (see {@code OrderLabel} line ~30), which
 * would silently defeat the snapshot freeze. Here {@code height}/{@code width}
 * come straight from {@code snapshot.preset.height_mm/width_mm}.
 *
 * <p>
 * The snapshot's {@code barcode_type} travels with the label, so one PDF can
 * hold labels of presets with different symbologies (OGC-1445).
 */
public class SnapshotLabel extends Label {

    private Float printWidthMm;
    private BarcodeLabelMaker.BarcodeType barcodeType;

    /**
     * Build a label whose frame and content come only from the snapshot.
     *
     * @param snapshot the frozen preset snapshot (must be non-null with a non-null
     *                 {@code preset} block)
     * @param labNo    the accession/lab number that becomes the barcode payload
     */
    public SnapshotLabel(PresetSnapshotDto snapshot, String labNo) {
        this(snapshot, labNo, Collections.emptyMap());
    }

    /**
     * Build a label whose frame and content come only from the snapshot, printing
     * next to each field name the value the order knows ({@code values}, keyed by
     * field key). A field without a value prints as a line to write on; the lab
     * number is the barcode's own text and is not repeated as a row.
     *
     * @param snapshot the frozen preset snapshot (must be non-null with a non-null
     *                 {@code preset} block)
     * @param labNo    the accession/lab number that becomes the barcode payload
     * @param values   the printed values by field key; may be empty
     */
    public SnapshotLabel(PresetSnapshotDto snapshot, String labNo, Map<String, String> values) {
        if (snapshot == null || snapshot.getPreset() == null) {
            throw new IllegalArgumentException("SnapshotLabel requires a snapshot with a non-null preset block");
        }
        PresetSnapshotDto.PresetSnapshotPreset preset = snapshot.getPreset();
        // The size MUST come from the snapshot — this is what AC-20 proves — and
        // it is the size the label prints at (OGC-1445).
        if (preset.getHeightMm() != null) {
            this.height = preset.getHeightMm().floatValue();
        }
        if (preset.getWidthMm() != null) {
            this.width = preset.getWidthMm().floatValue();
        }
        if (preset.getHeightMm() != null && preset.getWidthMm() != null && this.height > 0 && this.width > 0) {
            this.printWidthMm = this.width;
        }
        this.barcodeType = symbologyOf(preset.getBarcodeType());
        Map<String, String> printed = values == null ? Collections.emptyMap() : values;
        // Snapshot fields render above the barcode, ordered by display_order. The
        // snapshot list is already ordered (preset.fields @OrderBy displayOrder) but
        // we sort defensively so JSONB read-order can never reshuffle the label.
        aboveFields = new ArrayList<>();
        List<PresetSnapshotDto.PresetSnapshotField> snapFields = snapshot.getFields();
        if (snapFields != null) {
            snapFields.stream().sorted((a, b) -> {
                int orderA = a.getDisplayOrder() == null ? Integer.MAX_VALUE : a.getDisplayOrder();
                int orderB = b.getDisplayOrder() == null ? Integer.MAX_VALUE : b.getDisplayOrder();
                return Integer.compare(orderA, orderB);
            }).forEach(field -> {
                if (LabelFieldKey.LAB_NUMBER.name().equals(field.getFieldKey())) {
                    return;
                }
                String fieldLabel = field.getFieldLabel() != null ? field.getFieldLabel() : field.getFieldKey();
                String value = printed.get(field.getFieldKey());
                LabelField labelField = new LabelField(fieldLabel == null ? "" : fieldLabel, value == null ? "" : value,
                        20);
                labelField.setDisplayFieldName(true);
                labelField.setUnderline(value == null || value.isBlank());
                aboveFields.add(labelField);
            });
        }
        belowFields = new ArrayList<>();
        setCode(labNo);
    }

    @Override
    public int getNumTextRowsBefore() {
        return getNumRows(getAboveFields());
    }

    @Override
    public int getNumTextRowsAfter() {
        return 0;
    }

    @Override
    public int getMaxNumLabels() {
        // Reprint render does not enforce a per-label cap (that lives on the
        // configurable order/specimen labels); the frozen qty drives copy count.
        return Integer.MAX_VALUE;
    }

    @Override
    public Float getPrintWidthMm() {
        return printWidthMm;
    }

    @Override
    public BarcodeLabelMaker.BarcodeType getBarcodeType() {
        return barcodeType;
    }

    /** The maker's symbology for a snapshot's barcode type; Code 128 when none. */
    static BarcodeLabelMaker.BarcodeType symbologyOf(String snapshotType) {
        String type = snapshotType == null ? "" : snapshotType.trim();
        if ("QR".equalsIgnoreCase(type)) {
            return BarcodeLabelMaker.BarcodeType.QR;
        }
        if ("DATAMATRIX".equalsIgnoreCase(type)) {
            return BarcodeLabelMaker.BarcodeType.DATAMATRIX;
        }
        return BarcodeLabelMaker.BarcodeType.BARCODE;
    }
}
