package org.openelisglobal.labelpreset.service;

import java.util.List;
import org.openelisglobal.labelpreset.form.LabelPresetForm;
import org.openelisglobal.labelpreset.valueholder.BarcodeType;
import org.openelisglobal.labelpreset.valueholder.LabelPreset;

/**
 * CRUD + lifecycle service for {@link LabelPreset} entities. Implements M3
 * admin operations. @Transactional is in the Impl (inherited from
 * AuditableBaseObjectServiceImpl or annotated per-method).
 */
public interface LabelPresetService {

    /**
     * Returns all presets optionally filtered by status and barcode type. Pass null
     * values to skip the corresponding filter.
     *
     * @param activeOnly  if true, return only active presets
     * @param barcodeType filter by barcode type, or null for all types
     * @return matching presets ordered by name
     */
    List<LabelPreset> list(Boolean activeOnly, BarcodeType barcodeType);

    /**
     * Creates a new preset from the given form. Applies normalizeName before
     * persistence. Throws {@code IllegalArgumentException} if a preset with the
     * same normalized name already exists.
     *
     * @param form      the write request
     * @param sysUserId audit user id
     * @return the persisted preset
     */
    LabelPreset create(LabelPresetForm form, String sysUserId);

    /**
     * Retrieves a preset by id.
     *
     * @param id the preset id
     * @return the preset, or null if not found
     */
    LabelPreset get(Integer id);

    /**
     * Full-replacement update of an existing preset. Throws
     * {@code IllegalArgumentException} if id not found, if attempting to rename a
     * system preset, or if name collision with another preset.
     *
     * @param id        the preset to update
     * @param form      the write request
     * @param sysUserId audit user id
     * @return the updated preset
     */
    LabelPreset update(Integer id, LabelPresetForm form, String sysUserId);

    /**
     * Toggles the is_active flag. Throws {@code IllegalStateException} if
     * attempting to deactivate a system preset.
     *
     * @param id        the preset id
     * @param active    the desired active state
     * @param sysUserId audit user id
     * @return the updated preset
     */
    LabelPreset toggleActive(Integer id, boolean active, String sysUserId);

    /**
     * Duplicates a preset under a new name. The duplicate is always non-system and
     * active. Throws {@code IllegalArgumentException} if name collision.
     *
     * @param id        the source preset id
     * @param newName   the name for the copy (after normalization)
     * @param sysUserId audit user id
     * @return the new preset copy
     */
    LabelPreset duplicate(Integer id, String newName, String sysUserId);

    /**
     * Normalizes a preset name: trim whitespace, then convert to lower-case. Used
     * internally for collision detection.
     *
     * @param input raw name input
     * @return normalized form
     */
    String normalizeName(String input);

    /**
     * The content field keys of the system preset with this name (case and
     * surrounding whitespace ignored), in display order, or {@code null} when no
     * system preset carries that name. The legacy label renderers read this to
     * print what the administrator chose on the preset (OGC-1218).
     */
    java.util.Set<String> systemPresetFieldKeys(String systemPresetName);

    /**
     * How a lab number in the site's format prints as Code 128 on an order or
     * specimen label this many millimetres wide (OGC-1445), so the preset editor
     * can say when the bars come out too thin to scan.
     *
     * @param widthMm   the label width
     * @param perSample whether the label is a specimen label, whose barcode adds
     *                  the tube number to the lab number
     */
    org.openelisglobal.labelpreset.dto.Code128Fit code128Fit(int widthMm, boolean perSample);

    /**
     * How a microbiology container code prints as Code 128 on a container label of
     * this size (OGC-1445). The code is 77 characters and its symbol is fitted into
     * the label's width and half its height, so the bars depend on both and no
     * minimum width is given: the editor points to QR or DATAMATRIX instead.
     */
    org.openelisglobal.labelpreset.dto.Code128Fit containerCode128Fit(int widthMm, int heightMm);
}
