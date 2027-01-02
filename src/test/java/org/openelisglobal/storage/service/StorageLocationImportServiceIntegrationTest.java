package org.openelisglobal.storage.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.StringReader;
import java.util.List;
import org.junit.After;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.storage.service.StorageLocationImportResult.Counts;
import org.springframework.beans.factory.annotation.Autowired;

public class StorageLocationImportServiceIntegrationTest extends BaseWebContextSensitiveTest {
    private static final String HEADER = "room,room_code,device,device_code,device_type,shelf,rack,rack_code,box,box_code,box_rows,box_columns\n";
    private static final String FULL = "IMP-Room,,IMP-Device,,freezer,IMP-Shelf,IMP-Rack,,IMP-Box,B1,8,12\n";
    private static final String ROOM_ONLY = "IMP-Room,,,,,,,,,,,\n";
    @Autowired
    private StorageLocationImportService service;

    @After
    public void removeImportedLocations() {
        jdbcTemplate.update("delete from storage_box where label = 'IMP-Box'");
        jdbcTemplate.update("delete from storage_rack where label = 'IMP-Rack'");
        jdbcTemplate.update("delete from storage_shelf where label in ('IMP-Shelf', 'IMP-Other')");
        jdbcTemplate.update("delete from storage_device where name = 'IMP-Device'");
        jdbcTemplate.update("delete from storage_room where trim(name) in ('IMP-Room', 'IMP-New')");
    }

    private StorageLocationImportResult importFile(String csv, boolean dryRun) {
        return service.importLocations(new StringReader(csv), dryRun, TEST_SYS_USER_ID);
    }

    private int roomCount() {
        return jdbcTemplate.queryForObject("select count(*) from storage_room where trim(name) = 'IMP-Room'",
                Integer.class);
    }

    @Test
    public void appliesCompletePathAndReusesAncestorsAcrossRowsAndImports() {
        String csv = HEADER + FULL + " imp-room ,,IMP-DEVICE,,,IMP-Other,,,,,,\n";
        var result = importFile(csv, false);
        assertTrue(result.applied());
        assertEquals(List.of(), result.errors());
        assertEquals(2, result.rowsRead());
        assertEquals(new Counts(1, 1, 2, 1, 1), result.created());
        assertEquals("the second row's room and device are new in this file", 0, result.reused());
        assertEquals(1, result.warnings().size());
        assertEquals(1, roomCount());
        assertEquals(Integer.valueOf(1), jdbcTemplate.queryForObject("""
                select count(*) from storage_box b
                join storage_rack r on r.id = b.parent_rack_id
                join storage_shelf s on s.id = r.parent_shelf_id
                join storage_device d on d.id = s.parent_device_id
                join storage_room m on m.id = d.parent_room_id
                where m.name = 'IMP-Room' and m.code = 'IMP-ROOM' and d.code = 'IMP-DEVICE'
                  and s.code = 'IMP-SHELF' and r.code = 'IMP-RACK' and b.code = 'B1'
                  and b.rows = 8 and b.columns = 12 and d.type = 'freezer'
                  and m.active and d.active and s.active and r.active and b.active
                  and b.fhir_uuid is not null and b.sys_user_id = '1'
                """, Integer.class));
        assertEquals(Integer.valueOf(0), jdbcTemplate.queryForObject(
                "select count(*) from freezer f join storage_device d on f.storage_device_id = d.id where d.name = 'IMP-Device'",
                Integer.class));

        var again = importFile(HEADER + "imp-room,,imp-device,,,imp-shelf,imp-rack,,imp-box,,,\n", false);
        assertEquals(List.of(), again.errors());
        assertEquals(5, again.reused());
        assertEquals(new Counts(0, 0, 0, 0, 0), again.created());
    }

    @Test
    public void previewsWithoutWriting() {
        var result = importFile(HEADER + FULL, true);
        assertTrue(result.dryRun());
        assertFalse(result.applied());
        assertEquals(new Counts(1, 1, 1, 1, 1), result.created());
        assertEquals(List.of(), result.errors());
        assertEquals(0, roomCount());
    }

    @Test
    public void reportsEachBadRowAndLeavesDatabaseUnchanged() {
        var result = importFile(HEADER + FULL + "IMP-Room,,IMP-Device,,,,IMP-Rack,,,,,\n"
                + "IMP-Room,,Other,,oven,,,,,,,\n" + "IMP-Room,,IMP-Device,,,IMP-Shelf,IMP-Rack,,Other,,1,1\n"
                + "IMP-Room,,IMP-Device,,,IMP-Shelf,IMP-Rack,,Other,B2,0,1\n", false);
        assertFalse(result.applied());
        assertEquals(5, result.rowsRead());
        assertEquals(List.of(3, 4, 5, 6), result.errors().stream().map(e -> e.row()).toList());
        assertEquals(List.of("rack", "device_type", "box_code", "box_rows"),
                result.errors().stream().map(e -> e.column()).toList());
        assertEquals(0, roomCount());
    }

    @Test
    public void reusesExistingTrimmedRoomWithoutChangingIt() {
        jdbcTemplate.update("""
                insert into storage_room (id, name, code, active, sys_user_id, fhir_uuid)
                values (nextval('storage_room_seq'), ' IMP-Room ', 'KEEP', true, 1, ?)
                """, java.util.UUID.randomUUID());
        var result = importFile(HEADER + "imp-room,IGNORE,,,,,,,,,,\n", false);
        assertEquals(List.of(), result.errors());
        assertEquals(1, result.reused());
        assertEquals(new Counts(0, 0, 0, 0, 0), result.created());
        assertEquals(List.of("Row 2: room_code IGNORE was ignored, room imp-room keeps its code KEEP"),
                result.warnings());
        assertEquals(1, roomCount());
        assertEquals("KEEP",
                jdbcTemplate.queryForObject("select code from storage_room where name = ' IMP-Room '", String.class));
    }

    @Test
    public void warnsOncePerCodeDifferenceAndNotForTheSameCode() {
        importFile(HEADER + FULL, false);
        String same = "IMP-Room,imp-room,IMP-Device,imp-device,,IMP-Shelf,IMP-Rack,imp-rack,IMP-Box,b1,,\n";
        String other = "IMP-Room,,IMP-Device,NEW,,IMP-Shelf,IMP-Rack,,IMP-Box,B9,,\n";
        var result = importFile(HEADER + same + other + other, false);
        assertEquals(List.of(), result.errors());
        assertTrue(result.applied());
        assertEquals(List.of("Row 3: device_code NEW was ignored, device IMP-Device keeps its code IMP-DEVICE",
                "Row 3: box_code B9 was ignored, box IMP-Box keeps its code B1"), result.warnings());
        assertEquals("B1",
                jdbcTemplate.queryForObject("select code from storage_box where label = 'IMP-Box'", String.class));
    }

    @Test
    public void rejectsInactiveLocationAtEveryLevelAndSavesNothing() {
        importFile(HEADER + FULL, false);
        String file = HEADER + "IMP-New,,,,,,,,,,,\n" + "IMP-Room,,IMP-Device,,,IMP-Shelf,IMP-Rack,,IMP-Box,,,\n";
        for (String level : List.of("room", "device", "shelf", "rack", "box")) {
            String nameColumn = level.equals("room") || level.equals("device") ? "name" : "label";
            String update = "update storage_" + level + " set active = ? where " + nameColumn + " ilike 'IMP-" + level
                    + "'";
            assertEquals(1, jdbcTemplate.update(update, false));
            for (boolean dryRun : new boolean[] { true, false }) {
                var result = importFile(file, dryRun);
                assertFalse(result.applied());
                assertEquals(1, result.errors().size());
                assertEquals(3, result.errors().get(0).row());
                assertEquals(level, result.errors().get(0).column());
                assertTrue(result.errors().get(0).message().startsWith("Existing " + level + " is inactive: IMP-"));
            }
            jdbcTemplate.update(update, true);
        }
        assertEquals(Integer.valueOf(0),
                jdbcTemplate.queryForObject("select count(*) from storage_room where name = 'IMP-New'", Integer.class));
    }

    @Test
    public void rejectsDuplicateBoxCodeWithinRack() {
        var result = importFile(HEADER + FULL + FULL.replace("IMP-Box", "Other"), false);
        assertEquals(1, result.errors().size());
        assertEquals(3, result.errors().get(0).row());
        assertEquals("box_code", result.errors().get(0).column());
        assertEquals(0, roomCount());
    }

    @Test
    public void rejectsEmptyFileAndMissingHeader() {
        for (String csv : List.of("", FULL, HEADER.replace("box_code,", ""))) {
            var result = importFile(csv, false);
            assertEquals(1, result.errors().size());
            assertEquals(1, result.errors().get(0).row());
            assertEquals("header", result.errors().get(0).column());
            assertFalse(result.applied());
        }
    }

    @Test
    public void acceptsBomReorderedMixedCaseHeadersAndQuotedFields() {
        String csv = "\uFEFF" + HEADER.replace("room,room_code", "Room_Code,ROOM") + ",\"IMP-Room, west\",,,,,,,,,,\n";
        var result = importFile(csv, true);
        assertEquals(List.of(), result.errors());
        assertEquals(new Counts(1, 0, 0, 0, 0), result.created());
    }

    @Test
    public void accepts5000RowsAndRejectsTheNextRow() {
        String csv = HEADER + ROOM_ONLY.repeat(5000);
        var preview = importFile(csv, true);
        assertEquals(List.of(), preview.errors());
        assertEquals(0, preview.reused());
        var result = importFile(csv + ROOM_ONLY, false);
        assertEquals(1, result.errors().size());
        assertEquals(5002, result.errors().get(0).row());
        assertFalse(result.applied());
        assertEquals(0, roomCount());
    }
}
