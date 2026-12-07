package org.openelisglobal.labelpreset.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.openelisglobal.barcode.BarcodeLabelMaker;
import org.openelisglobal.barcode.labeltype.SnapshotLabel;
import org.openelisglobal.common.provider.validation.AccessionNumberValidatorFactory.AccessionFormat;
import org.openelisglobal.common.provider.validation.IAccessionNumberValidator;
import org.openelisglobal.common.service.AuditableBaseObjectServiceImpl;
import org.openelisglobal.common.util.ConfigurationProperties;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.IntegerUtil;
import org.openelisglobal.labelpreset.dao.LabelPresetDAO;
import org.openelisglobal.labelpreset.dto.Code128Fit;
import org.openelisglobal.labelpreset.form.LabelPresetForm;
import org.openelisglobal.labelpreset.valueholder.BarcodeType;
import org.openelisglobal.labelpreset.valueholder.FieldSourceType;
import org.openelisglobal.labelpreset.valueholder.LabelFieldKey;
import org.openelisglobal.labelpreset.valueholder.LabelPreset;
import org.openelisglobal.labelpreset.valueholder.LabelPresetField;
import org.openelisglobal.labelpreset.valueholder.PresetSnapshotDto;
import org.openelisglobal.microbiology.service.MicroContainerLabelSymbol;
import org.openelisglobal.sample.util.AccessionNumberUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** {@inheritDoc} */
@Service
public class LabelPresetServiceImpl extends AuditableBaseObjectServiceImpl<LabelPreset, Integer>
        implements LabelPresetService {

    @Autowired
    protected LabelPresetDAO baseObjectDAO;

    public LabelPresetServiceImpl() {
        super(LabelPreset.class);
    }

    @Override
    protected LabelPresetDAO getBaseObjectDAO() {
        return baseObjectDAO;
    }

    // ── List ─────────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public List<LabelPreset> list(Boolean activeOnly, BarcodeType barcodeType) {
        List<LabelPreset> all;
        if (barcodeType != null) {
            all = baseObjectDAO.listByBarcodeType(barcodeType);
        } else {
            all = getAll();
        }
        if (Boolean.TRUE.equals(activeOnly)) {
            all = all.stream().filter(p -> Boolean.TRUE.equals(p.getIsActive())).collect(Collectors.toList());
        }
        // Initialize the lazy fields collection within this read transaction so the
        // controller can serialize the (detached) entities to JSON without a
        // LazyInitializationException (constitution: services compile all data within
        // the transaction).
        all.forEach(p -> org.hibernate.Hibernate.initialize(p.getFields()));
        return all;
    }

    // ── Create ───────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public LabelPreset create(LabelPresetForm form, String sysUserId) {
        String normalized = normalizeName(form.getName());
        checkNameConflict(null, normalized);

        LabelPreset preset = new LabelPreset();
        preset.setSysUserId(sysUserId);
        preset.setName(displayName(form.getName()));
        applyForm(preset, form);
        preset.setIsSystem(false);
        insert(preset);
        return preset;
    }

    // ── Get ──────────────────────────────────────────────────────────────────

    @Override
    @Transactional(readOnly = true)
    public LabelPreset get(Integer id) {
        LabelPreset preset = baseObjectDAO.get(id).orElse(null);
        if (preset != null) {
            // Initialize lazy fields within this read transaction (see list()).
            org.hibernate.Hibernate.initialize(preset.getFields());
        }
        return preset;
    }

    // ── Update ───────────────────────────────────────────────────────────────

    /**
     * {@inheritDoc}
     *
     * <p>
     * A System preset keeps its stored display name whatever case the client echoes
     * it in; normalisation is for collision detection only, never for storage
     * (OGC-1227 defect 5).
     */
    @Override
    @Transactional
    public LabelPreset update(Integer id, LabelPresetForm form, String sysUserId) {
        LabelPreset preset = requireExists(id);
        String normalized = normalizeName(form.getName());
        if (Boolean.TRUE.equals(preset.getIsSystem())) {
            // System presets may not be renamed
            if (!normalized.equals(normalizeName(preset.getName()))) {
                throw new IllegalArgumentException("System presets cannot be renamed");
            }
            // System presets may not be deactivated via PUT either
            if (form.getIsActive() != null && !form.getIsActive()) {
                throw new IllegalStateException("System presets cannot be deactivated");
            }
        } else {
            checkNameConflict(id, normalized);
            preset.setName(displayName(form.getName()));
        }
        preset.setSysUserId(sysUserId);
        applyForm(preset, form);
        update(preset);
        return preset;
    }

    // ── Toggle active ────────────────────────────────────────────────────────

    @Override
    @Transactional
    public LabelPreset toggleActive(Integer id, boolean active, String sysUserId) {
        LabelPreset preset = requireExists(id);
        if (!active && Boolean.TRUE.equals(preset.getIsSystem())) {
            throw new IllegalStateException("System presets cannot be deactivated");
        }
        preset.setIsActive(active);
        preset.setSysUserId(sysUserId);
        update(preset);
        return preset;
    }

    // ── Duplicate ────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public LabelPreset duplicate(Integer id, String newName, String sysUserId) {
        LabelPreset source = requireExists(id);
        String normalized = normalizeName(newName);
        checkNameConflict(null, normalized);

        LabelPreset copy = new LabelPreset();
        copy.setSysUserId(sysUserId);
        copy.setName(newName != null ? newName.trim() : normalized);
        copy.setHeightMm(source.getHeightMm());
        copy.setWidthMm(source.getWidthMm());
        copy.setBarcodeType(source.getBarcodeType());
        copy.setPrintsPerContainer(source.getPrintsPerContainer());
        copy.setDefaultPerContainer(source.getDefaultPerContainer());
        copy.setMaxPerContainer(source.getMaxPerContainer());
        copy.setPrintsPerOrder(source.getPrintsPerOrder());
        copy.setPrintsPerSample(source.getPrintsPerSample());
        copy.setDefaultPerOrder(source.getDefaultPerOrder());
        copy.setMaxPerOrder(source.getMaxPerOrder());
        copy.setDefaultPerSample(source.getDefaultPerSample());
        copy.setMaxPerSample(source.getMaxPerSample());
        copy.setIsSystem(false);
        copy.setIsActive(true);

        // Copy fields
        for (LabelPresetField srcField : source.getFields()) {
            LabelPresetField f = new LabelPresetField();
            f.setPreset(copy);
            f.setFieldKey(srcField.getFieldKey());
            f.setSourceType(srcField.getSourceType());
            f.setIsRequired(srcField.getIsRequired());
            f.setDisplayOrder(srcField.getDisplayOrder());
            copy.getFields().add(f);
        }

        insert(copy);
        return copy;
    }

    // ── normalizeName ────────────────────────────────────────────────────────

    @Override
    public String normalizeName(String input) {
        if (input == null) {
            return "";
        }
        return input.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> systemPresetFieldKeys(String systemPresetName) {
        String wanted = normalizeName(systemPresetName);
        if (wanted.isEmpty()) {
            return null;
        }
        Optional<LabelPreset> preset = getAll().stream()
                .filter(p -> Boolean.TRUE.equals(p.getIsSystem()) && normalizeName(p.getName()).equals(wanted))
                .findFirst();
        if (preset.isEmpty()) {
            return null;
        }
        Set<String> keys = new LinkedHashSet<>();
        preset.get().getFields().stream()
                .sorted(Comparator.comparing(LabelPresetField::getDisplayOrder,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .map(LabelPresetField::getFieldKey).forEach(keys::add);
        return keys;
    }

    /**
     * The narrowest Code 128 bar a 203 dpi label printer, the common thermal
     * resolution, prints reliably: two printer dots.
     */
    static final float MINIMUM_CODE128_BAR_MM = 0.25f;

    @Override
    public Code128Fit code128Fit(int widthMm, boolean perSample) {
        String format = ConfigurationProperties.getInstance().getPropertyValueUpperCase(Property.AccessionFormat);
        String labNumber = exampleLabNumber(format, validatorFor(format), DateUtil.getTwoDigitYear())
                + (perSample ? ".1" : "");
        PresetSnapshotDto snapshot = new PresetSnapshotDto();
        PresetSnapshotDto.PresetSnapshotPreset size = new PresetSnapshotDto.PresetSnapshotPreset();
        size.setWidthMm(widthMm);
        size.setHeightMm(25);
        snapshot.setPreset(size);
        float barWidthMm = BarcodeLabelMaker.narrowestCode128BarMm(new SnapshotLabel(snapshot, labNumber));
        int minimumWidthMm = (int) Math.ceil(widthMm * MINIMUM_CODE128_BAR_MM / barWidthMm);
        return new Code128Fit(labNumber, barWidthMm, MINIMUM_CODE128_BAR_MM, minimumWidthMm);
    }

    @Override
    public Code128Fit containerCode128Fit(int widthMm, int heightMm) {
        String code = MicroContainerLabelSymbol.EXAMPLE_CODE;
        return new Code128Fit(code, MicroContainerLabelSymbol.narrowestCode128BarMm(code, widthMm, heightMm),
                MINIMUM_CODE128_BAR_MM, null);
    }

    private static IAccessionNumberValidator validatorFor(String format) {
        for (AccessionFormat known : AccessionFormat.values()) {
            if (known.name().equals(format)) {
                return AccessionNumberUtil.getAccessionNumberValidator(known);
            }
        }
        return AccessionNumberUtil.getMainAccessionNumberValidator();
    }

    /**
     * A lab number laid out the way the site's generator lays them out, built
     * without asking the generator: asking it for the next number reserves one in
     * some formats. It is the year's first number; an ALPHANUM counter is base 27
     * and most of its values end in a letter, which adds bars, so that example ends
     * in one.
     */
    static String exampleLabNumber(String accessionFormat, IAccessionNumberValidator validator, String twoDigitYear) {
        String prefix = validator == null ? "" : StringUtils.defaultString(validator.getPrefix());
        int length = validator == null ? prefix.length() : validator.getMaxAccessionLength();
        if (AccessionFormat.ALPHANUM.name().equals(accessionFormat)) {
            return twoDigitYear + prefix + StringUtils.leftPad(IntegerUtil.toStringBase27(26), 6, '0');
        }
        String start = prefix;
        if (AccessionFormat.SITEYEARNUM.name().equals(accessionFormat)) {
            start = prefix + twoDigitYear;
        } else if (AccessionFormat.YEARNUM_SIX.name().equals(accessionFormat)
                || AccessionFormat.YEARNUM_SEVEN.name().equals(accessionFormat)) {
            start = twoDigitYear;
        } else if (AccessionFormat.YEARNUM_DASH_SEVEN.name().equals(accessionFormat)) {
            start = twoDigitYear + "-";
        }
        return start + StringUtils.leftPad("1", length - start.length(), '0');
    }

    // ── Private helpers ──────────────────────────────────────────────────────

    private LabelPreset requireExists(Integer id) {
        LabelPreset preset = get(id);
        if (preset == null) {
            throw new IllegalArgumentException("LabelPreset not found: " + id);
        }
        return preset;
    }

    /** The name as the administrator typed it, trimmed; case is preserved. */
    private String displayName(String input) {
        return input != null ? input.trim() : "";
    }

    /**
     * Checks that no other preset has the same normalized name. Excludes the preset
     * with the given id when non-null (for update scenarios).
     */
    private void checkNameConflict(Integer excludeId, String normalizedName) {
        List<LabelPreset> all = getAll();
        Optional<LabelPreset> conflict = all.stream().filter(p -> normalizeName(p.getName()).equals(normalizedName)
                && (excludeId == null || !excludeId.equals(p.getId()))).findFirst();
        if (conflict.isPresent()) {
            throw new IllegalArgumentException("A preset with name '" + normalizedName + "' already exists");
        }
    }

    /**
     * Applies the scalar form values to the preset and reconciles its content
     * fields. A {@code null} field list means the request did not mention fields
     * and the stored ones stay as they are; an empty list clears them.
     */
    private void applyForm(LabelPreset preset, LabelPresetForm form) {
        if (!form.isAtLeastOneScopeSelected() || !form.isMaxPerContainerGteDefault())
            throw new IllegalArgumentException("error.labelpreset.maxPerContainer.lte");
        preset.setPrintsPerContainer(Boolean.TRUE.equals(form.getPrintsPerContainer()));
        preset.setDefaultPerContainer(form.getDefaultPerContainer());
        preset.setMaxPerContainer(form.getMaxPerContainer());
        preset.setHeightMm(form.getHeightMm());
        preset.setWidthMm(form.getWidthMm());
        preset.setBarcodeType(form.getBarcodeType());
        preset.setPrintsPerOrder(form.getPrintsPerOrder() != null ? form.getPrintsPerOrder() : false);
        preset.setPrintsPerSample(form.getPrintsPerSample() != null ? form.getPrintsPerSample() : true);
        preset.setDefaultPerOrder(form.getDefaultPerOrder() != null ? form.getDefaultPerOrder() : 0);
        preset.setMaxPerOrder(form.getMaxPerOrder() != null ? form.getMaxPerOrder() : 10);
        preset.setDefaultPerSample(form.getDefaultPerSample() != null ? form.getDefaultPerSample() : 0);
        preset.setMaxPerSample(form.getMaxPerSample() != null ? form.getMaxPerSample() : 10);
        preset.setIsActive(form.getIsActive() != null ? form.getIsActive() : true);

        if (form.getFields() != null || preset.getId() == null) {
            replaceFields(preset, form.getFields() == null ? List.of() : form.getFields());
        }
    }

    /**
     * Lab Number is on every preset, required and first (FR-008, OGC-1218); the
     * selectable fields follow in the requested order, renumbered from 2 without
     * gaps, so the unique display orders always hold whatever a client sent.
     */
    static List<LabelPresetForm.FieldEntry> withLabNumberFirst(List<LabelPresetForm.FieldEntry> entries) {
        List<LabelPresetForm.FieldEntry> others = new ArrayList<>();
        for (LabelPresetForm.FieldEntry entry : entries) {
            if (entry == null || entry.getFieldKey() == null
                    || LabelFieldKey.LAB_NUMBER.name().equals(entry.getFieldKey().trim())) {
                continue;
            }
            others.add(entry);
        }
        others.sort(Comparator
                .comparing(entry -> entry.getDisplayOrder() == null ? Integer.MAX_VALUE : entry.getDisplayOrder()));
        List<LabelPresetForm.FieldEntry> ordered = new ArrayList<>();
        LabelPresetForm.FieldEntry labNumber = new LabelPresetForm.FieldEntry();
        labNumber.setFieldKey(LabelFieldKey.LAB_NUMBER.name());
        labNumber.setIsRequired(true);
        labNumber.setDisplayOrder(1);
        ordered.add(labNumber);
        int position = 2;
        for (LabelPresetForm.FieldEntry entry : others) {
            LabelPresetForm.FieldEntry copy = new LabelPresetForm.FieldEntry();
            copy.setFieldKey(entry.getFieldKey().trim());
            copy.setIsRequired(Boolean.TRUE.equals(entry.getIsRequired()));
            copy.setDisplayOrder(position++);
            ordered.add(copy);
        }
        return ordered;
    }

    /**
     * Reconciles the preset's content fields with the requested entries, matching
     * existing rows by field key so row ids survive a save and only the rows the
     * request dropped are removed.
     *
     * <p>
     * Within one flush Hibernate issues entity inserts before orphan deletes and
     * runs updates in declaration order, so re-inserting a key or swapping two
     * display orders collides with the unique {@code (preset_id, display_order)}
     * and {@code (preset_id, field_key)} indexes and the save dies with a 500
     * (OGC-1227 defect 2). Retained rows are therefore parked on negative display
     * orders and flushed first, which also flushes the orphan deletes, before the
     * final orders and the new rows are written.
     */
    private void replaceFields(LabelPreset preset, List<LabelPresetForm.FieldEntry> entries) {
        Map<String, LabelPresetForm.FieldEntry> requested = new LinkedHashMap<>();
        for (LabelPresetForm.FieldEntry entry : withLabNumberFirst(entries)) {
            requested.put(entry.getFieldKey(), entry);
        }

        List<LabelPresetField> current = preset.getFields();
        current.removeIf(field -> !requested.containsKey(field.getFieldKey()));
        if (preset.getId() != null && !current.isEmpty()) {
            int parked = -1;
            for (LabelPresetField field : current) {
                field.setDisplayOrder(parked--);
            }
            baseObjectDAO.update(preset);
        }

        Map<String, LabelPresetField> existing = new LinkedHashMap<>();
        for (LabelPresetField field : current) {
            existing.putIfAbsent(field.getFieldKey(), field);
        }
        for (Map.Entry<String, LabelPresetForm.FieldEntry> requestedEntry : requested.entrySet()) {
            LabelPresetField field = existing.get(requestedEntry.getKey());
            if (field == null) {
                field = new LabelPresetField();
                field.setPreset(preset);
                field.setFieldKey(requestedEntry.getKey());
                field.setSourceType(FieldSourceType.SYSTEM);
                current.add(field);
            }
            field.setIsRequired(Boolean.TRUE.equals(requestedEntry.getValue().getIsRequired()));
            field.setDisplayOrder(requestedEntry.getValue().getDisplayOrder());
        }
    }
}
