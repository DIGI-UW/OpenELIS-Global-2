package org.openelisglobal.storage.fhir;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

import java.util.UUID;
import org.hl7.fhir.r4.model.CodeableConcept;
import org.hl7.fhir.r4.model.Coding;
import org.hl7.fhir.r4.model.Location;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.storage.dao.SampleStorageAssignmentDAO;
import org.openelisglobal.storage.valueholder.StorageBox;
import org.openelisglobal.storage.valueholder.StorageDevice;
import org.openelisglobal.storage.valueholder.StorageRack;
import org.openelisglobal.storage.valueholder.StorageRoom;
import org.openelisglobal.storage.valueholder.StorageShelf;
import org.springframework.test.util.ReflectionTestUtils;

@RunWith(MockitoJUnitRunner.class)
public class StorageLocationFhirTransformTest {

    @Mock
    private SampleStorageAssignmentDAO sampleStorageAssignmentDAO;

    private StorageLocationFhirTransform transform;
    private StorageRoom room;
    private StorageDevice device;
    private StorageShelf shelf;
    private StorageRack rack;
    private StorageBox box;

    @Before
    public void setUp() {
        transform = new StorageLocationFhirTransform();
        ReflectionTestUtils.setField(transform, "sampleStorageAssignmentDAO", sampleStorageAssignmentDAO);

        room = new StorageRoom();
        room.setFhirUuid(UUID.randomUUID());
        room.setCode("ROOM-1");
        room.setName("Room");
        room.setActive(true);

        device = new StorageDevice();
        device.setFhirUuid(UUID.randomUUID());
        device.setCode("DEVICE-1");
        device.setName("Device");
        device.setType("freezer");
        device.setParentRoom(room);
        device.setActive(true);

        shelf = new StorageShelf();
        shelf.setFhirUuid(UUID.randomUUID());
        shelf.setLabel("Shelf-1");
        shelf.setParentDevice(device);
        shelf.setActive(true);

        rack = new StorageRack();
        rack.setFhirUuid(UUID.randomUUID());
        rack.setLabel("Rack-1");
        rack.setParentShelf(shelf);
        rack.setActive(true);

        box = new StorageBox();
        box.setFhirUuid(UUID.randomUUID());
        box.setLabel("Box-1");
        box.setParentRack(rack);
        box.setActive(true);
        when(sampleStorageAssignmentDAO.isBoxOccupied(box)).thenReturn(false);
    }

    @Test
    public void testTransformStorageRoomPhysicalTypeAndHierarchyTag() {
        Location location = transform.transformToFhirLocation(room);

        assertPhysicalType(location, "ro", "Room", "Storage Room");
        assertHierarchyTag(location, "room", "Room");
    }

    @Test
    public void testTransformStorageDevicePhysicalTypeAndHierarchyTag() {
        Location location = transform.transformToFhirLocation(device);

        assertPhysicalType(location, "ca", "Cabinet", "Storage Equipment");
        assertHierarchyTag(location, "device", "Device");
    }

    @Test
    public void testTransformStorageShelfPhysicalTypeAndHierarchyTag() {
        Location location = transform.transformToFhirLocation(shelf);

        assertPhysicalType(location, null, null, "Storage Shelf");
        assertHierarchyTag(location, "shelf", "Shelf");
    }

    @Test
    public void testTransformStorageRackPhysicalTypeAndHierarchyTag() {
        Location location = transform.transformToFhirLocation(rack);

        assertPhysicalType(location, null, null, "Storage Rack");
        assertHierarchyTag(location, "rack", "Rack");
    }

    @Test
    public void testTransformStorageBoxPhysicalTypeAndHierarchyTag() {
        Location location = transform.transformToFhirLocation(box);

        assertPhysicalType(location, null, null, "Storage Box");
        assertHierarchyTag(location, "box", "Box");
    }

    private void assertPhysicalType(Location location, String code, String display, String text) {
        CodeableConcept physicalType = location.getPhysicalType();
        assertEquals(text, physicalType.getText());
        if (code == null) {
            assertTrue(physicalType.getCoding().isEmpty());
        } else {
            assertEquals(1, physicalType.getCoding().size());
            assertEquals("http://terminology.hl7.org/CodeSystem/location-physical-type",
                    physicalType.getCodingFirstRep().getSystem());
            assertEquals(code, physicalType.getCodingFirstRep().getCode());
            assertEquals(display, physicalType.getCodingFirstRep().getDisplay());
        }
    }

    private void assertHierarchyTag(Location location, String code, String display) {
        for (Coding tag : location.getMeta().getTag()) {
            if (StorageLocationFhirTransform.STORAGE_HIERARCHY_TAG_SYSTEM.equals(tag.getSystem())) {
                assertEquals(code, tag.getCode());
                assertEquals(display, tag.getDisplay());
                return;
            }
        }
        fail("Storage hierarchy tag should be present");
    }
}
