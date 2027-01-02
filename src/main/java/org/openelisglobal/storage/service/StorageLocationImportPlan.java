package org.openelisglobal.storage.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import org.apache.commons.csv.CSVRecord;
import org.openelisglobal.common.valueholder.BaseObject;
import org.openelisglobal.storage.valueholder.StorageBox;
import org.openelisglobal.storage.valueholder.StorageDevice;
import org.openelisglobal.storage.valueholder.StorageRack;
import org.openelisglobal.storage.valueholder.StorageRoom;
import org.openelisglobal.storage.valueholder.StorageShelf;

/**
 * Per-file working state. Previewing never invokes the entities' FHIR
 * persistence hooks.
 */
final class StorageLocationImportPlan {
    private static final List<String> LEVELS = List.of("room", "device", "shelf", "rack", "box");

    private final StorageLocationService locations;
    private final CodeGenerationService generator;
    private final CodeValidationService validator;
    private final String sysUserId;
    private final List<BaseObject<Integer>> pending = new ArrayList<>();
    private final Level<StorageRoom> rooms;
    private final Level<StorageDevice> devices;
    private final Level<StorageShelf> shelves;
    private final Level<StorageRack> racks;
    private final Level<StorageBox> boxes;
    private final Set<Object> reused = Collections.newSetFromMap(new IdentityHashMap<>());
    /** Code differences by message, with the first row that has each one. */
    private final Map<String, Integer> codeWarnings = new LinkedHashMap<>();
    boolean monitoringOmitted;

    StorageLocationImportPlan(StorageLocationService locations, CodeGenerationService generator,
            CodeValidationService validator, String sysUserId) {
        this.locations = locations;
        this.generator = generator;
        this.validator = validator;
        this.sysUserId = sysUserId;
        rooms = new Level<>("room", ignored -> locations.getRooms(), StorageRoom::getName, StorageRoom::getCode,
                StorageRoom::getActive);
        devices = new Level<>("device", locations::getDevicesByRoom, StorageDevice::getName, StorageDevice::getCode,
                StorageDevice::getActive);
        shelves = new Level<>("shelf", locations::getShelvesByDevice, StorageShelf::getLabel, StorageShelf::getCode,
                StorageShelf::getActive);
        racks = new Level<>("rack", locations::getRacksByShelf, StorageRack::getLabel, StorageRack::getCode,
                StorageRack::getActive);
        boxes = new Level<>("box", locations::getBoxesByRack, StorageBox::getLabel, StorageBox::getCode,
                StorageBox::getActive);
    }

    void add(CSVRecord record, int rowNumber) {
        validatePath(record);
        var row = new Row(record);
        var room = row.resolve(rooms, null, codes -> {
            var entity = new StorageRoom();
            entity.setName(record.get("room"));
            entity.setCode(code(record, "room", codes));
            entity.setActive(true);
            return entity;
        });
        var device = row.resolve(devices, room, codes -> {
            var entity = new StorageDevice();
            entity.setParentRoom(room);
            entity.setName(record.get("device"));
            entity.setCode(code(record, "device", codes));
            if (row.deviceType == null) {
                throw new InvalidCell("device_type", "A new device requires a type");
            }
            entity.setTypeEnum(row.deviceType);
            entity.setActive(true);
            return entity;
        });
        var shelf = row.resolve(shelves, device, codes -> {
            var entity = new StorageShelf();
            entity.setParentDevice(device);
            entity.setLabel(record.get("shelf"));
            String generated = generator.generateCodeWithConflictResolution(entity.getLabel(), "shelf", codes);
            entity.setCode(checkedCode("shelf", generated, codes));
            entity.setActive(true);
            return entity;
        });
        var rack = row.resolve(racks, shelf, codes -> {
            var entity = new StorageRack();
            entity.setParentShelf(shelf);
            entity.setLabel(record.get("rack"));
            entity.setCode(code(record, "rack", codes));
            entity.setActive(true);
            return entity;
        });
        row.resolve(boxes, rack, codes -> {
            var entity = new StorageBox();
            entity.setParentRack(rack);
            entity.setLabel(record.get("box"));
            String boxCode = record.get("box_code");
            if (boxCode.isBlank()) {
                throw new InvalidCell("box_code", "A new box requires a code");
            }
            CodeValidationResult format = validator.validateFormat(boxCode);
            if (!format.isValid()) {
                throw new InvalidCell("box_code", format.getErrorMessage());
            }
            if (codes.contains(boxCode)) {
                throw new InvalidCell("box_code", "Box code must be unique within the rack");
            }
            entity.setCode(boxCode);
            if (row.boxRows == null || row.boxColumns == null) {
                throw new InvalidCell(row.boxRows == null ? "box_rows" : "box_columns",
                        "A new box requires grid dimensions");
            }
            entity.setRows(row.boxRows);
            entity.setColumns(row.boxColumns);
            entity.setActive(true);
            return entity;
        });
        // Make only complete, valid paths available to subsequent rows.
        row.additions.forEach(Runnable::run);
        reused.addAll(row.matches);
        row.codeWarnings.forEach(warning -> codeWarnings.putIfAbsent(warning, rowNumber));
    }

    private static void validatePath(CSVRecord record) {
        if (record.get("room").isBlank()) {
            throw new InvalidCell("room", "Room is required");
        }
        for (int i = 0; i < LEVELS.size(); i++) {
            String column = LEVELS.get(i);
            String value = record.get(column);
            if (i > 0 && !value.isBlank() && record.get(LEVELS.get(i - 1)).isBlank()) {
                throw new InvalidCell(column, column + " requires " + LEVELS.get(i - 1));
            }
            checkLength(column, value, i < 2 ? 255 : 100);
        }
        for (String column : StorageLocationImportService.COLUMNS) {
            int separator = column.indexOf('_');
            if (separator >= 0 && !record.get(column).isEmpty()) {
                String owner = column.substring(0, separator);
                if (record.get(owner).isBlank()) {
                    throw new InvalidCell(column, column + " requires " + owner);
                }
                if (column.endsWith("_code")) {
                    checkLength(column, record.get(column), column.equals("room_code") ? 50 : 10);
                }
            }
        }
    }

    private static void checkLength(String column, String value, int limit) {
        if (value.length() > limit) {
            throw new InvalidCell(column, "Maximum length is " + limit + " characters");
        }
    }

    private String code(CSVRecord record, String level, Set<String> existing) {
        String column = level + "_code";
        String value = record.get(column);
        if (value.isBlank()) {
            value = generator.generateUniqueCode(record.get(level), level, existing::contains);
        }
        return checkedCode(column, value, existing);
    }

    private String checkedCode(String column, String value, Set<String> existing) {
        CodeValidationResult result = validator.validateFormat(value);
        if (!result.isValid()) {
            throw new InvalidCell(column, result.getErrorMessage());
        }
        if (existing.contains(result.getNormalizedCode())) {
            throw new InvalidCell(column, "Code already exists in this location");
        }
        return result.getNormalizedCode();
    }

    private static Integer dimension(CSVRecord record, String column) {
        if (record.get(column).isBlank()) {
            return null;
        }
        try {
            int value = Integer.parseInt(record.get(column));
            if (value >= 1) {
                return value;
            }
        } catch (NumberFormatException ignored) {
            // Missing, fractional and out-of-range values share the same error.
        }
        throw new InvalidCell(column, "Expected a positive integer");
    }

    /** Distinct locations already saved that the file names. */
    int reused() {
        return reused.size();
    }

    List<String> warnings() {
        List<String> warnings = new ArrayList<>();
        codeWarnings.forEach((warning, row) -> warnings.add("Row " + row + ": " + warning));
        if (monitoringOmitted) {
            warnings.add("Freezer and refrigerator monitoring must be configured separately.");
        }
        return warnings;
    }

    StorageLocationImportResult.Counts counts() {
        return new StorageLocationImportResult.Counts(rooms.created, devices.created, shelves.created, racks.created,
                boxes.created);
    }

    void save() {
        for (var entity : pending) {
            if (entity instanceof StorageRoom room) {
                locations.createRoom(room);
            } else {
                locations.insert(entity);
            }
        }
    }

    private final class Row {
        final CSVRecord record;
        final List<Runnable> additions = new ArrayList<>();
        final StorageDevice.DeviceType deviceType;
        final Integer boxRows;
        final Integer boxColumns;
        /** Locations already saved that this row names. */
        final List<Object> matches = new ArrayList<>();
        final List<String> codeWarnings = new ArrayList<>();

        Row(CSVRecord record) {
            this.record = record;
            String type = record.get("device_type");
            try {
                deviceType = type.isBlank() ? null : StorageDevice.DeviceType.fromValue(type);
            } catch (IllegalArgumentException e) {
                throw new InvalidCell("device_type", "Expected freezer, refrigerator, cabinet or other");
            }
            boxRows = dimension(record, "box_rows");
            boxColumns = dimension(record, "box_columns");
        }

        <T extends BaseObject<Integer>> T resolve(Level<T> level, BaseObject<Integer> parent,
                Function<Set<String>, T> create) {
            String name = record.get(level.column);
            if (name.isBlank()) {
                return null;
            }
            Siblings<T> siblings = level.children(parent);
            if (siblings.ambiguous.contains(key(name))) {
                throw new InvalidCell(level.column, "More than one existing location matches this name");
            }
            T existing = siblings.byName.get(key(name));
            if (existing != null) {
                if (!Boolean.TRUE.equals(level.active.apply(existing))) {
                    throw new InvalidCell(level.column, "Existing " + level.column + " is inactive: " + name);
                }
                warnIfCodeDiffers(level, existing, name);
                if (existing.getId() != null) {
                    matches.add(existing);
                }
                return existing;
            }
            T entity = create.apply(siblings.codes);
            entity.setSysUserId(sysUserId);
            additions.add(() -> {
                level.index(siblings, entity);
                level.created++;
                pending.add(entity);
                if (entity instanceof StorageDevice d
                        && ("freezer".equals(d.getType()) || "refrigerator".equals(d.getType()))) {
                    monitoringOmitted = true;
                }
            });
            return entity;
        }

        private <T> void warnIfCodeDiffers(Level<T> level, T existing, String name) {
            String column = level.column + "_code";
            if (!record.isMapped(column) || record.get(column).isBlank()) {
                return;
            }
            String kept = level.code.apply(existing);
            if (!record.get(column).equalsIgnoreCase(kept)) {
                codeWarnings.add(column + " " + record.get(column) + " was ignored, " + level.column + " " + name
                        + " keeps its code " + kept);
            }
        }
    }

    private static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static final class Siblings<T> {
        final Map<String, T> byName = new HashMap<>();
        final Set<String> ambiguous = new HashSet<>();
        final Set<String> codes = new HashSet<>();
    }

    private static final class Level<T> {
        final String column;
        final Function<Integer, List<T>> load;
        final Function<T, String> name;
        final Function<T, String> code;
        final Function<T, Boolean> active;
        final Map<BaseObject<Integer>, Siblings<T>> byParent = new IdentityHashMap<>();
        int created;

        Level(String column, Function<Integer, List<T>> load, Function<T, String> name, Function<T, String> code,
                Function<T, Boolean> active) {
            this.column = column;
            this.load = load;
            this.name = name;
            this.code = code;
            this.active = active;
        }

        Siblings<T> children(BaseObject<Integer> parent) {
            return byParent.computeIfAbsent(parent, p -> {
                var siblings = new Siblings<T>();
                if (p == null || p.getId() != null) {
                    load.apply(p == null ? null : p.getId()).forEach(entity -> index(siblings, entity));
                }
                return siblings;
            });
        }

        void index(Siblings<T> siblings, T entity) {
            String key = key(name.apply(entity));
            if (siblings.byName.putIfAbsent(key, entity) != null) {
                siblings.ambiguous.add(key);
            }
            siblings.codes.add(code.apply(entity));
        }
    }

    static final class InvalidCell extends RuntimeException {
        final String column;

        InvalidCell(String column, String message) {
            super(message);
            this.column = column;
        }
    }
}
