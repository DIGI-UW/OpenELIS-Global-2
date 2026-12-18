package org.openelisglobal.storage.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.storage.valueholder.StorageDevice;

@RunWith(MockitoJUnitRunner.class)
public class StorageDashboardServiceFilterDevicesTest {

    @Mock
    private StorageLocationService storageLocationService;

    @InjectMocks
    private StorageDashboardServiceImpl service;

    @Test
    public void filterDevicesForAPI_byDeviceType_matchesDeviceTypeKey() {
        Map<String, Object> freezer = deviceMap(1, "Freezer -80C", "freezer", 10, true);
        Map<String, Object> fridge = deviceMap(2, "Fridge 4C", "refrigerator", 10, true);
        when(storageLocationService.getDevicesForAPI(null)).thenReturn(List.of(freezer, fridge));

        List<Map<String, Object>> result = service.filterDevicesForAPI(StorageDevice.DeviceType.FREEZER, null, null);

        assertEquals(1, result.size());
        assertEquals(1, result.get(0).get("id"));
        assertEquals("freezer", result.get(0).get("deviceType"));
    }

    @Test
    public void filterDevicesForAPI_byDeviceTypeRoomAndActive_combinesAllFilters() {
        Map<String, Object> matching = deviceMap(1, "Freezer A", "freezer", 10, true);
        Map<String, Object> inactive = deviceMap(2, "Freezer B", "freezer", 10, false);
        Map<String, Object> otherRoom = deviceMap(3, "Freezer C", "freezer", 20, true);
        Map<String, Object> otherType = deviceMap(4, "Cabinet A", "cabinet", 10, true);
        when(storageLocationService.getDevicesForAPI(null))
                .thenReturn(List.of(matching, inactive, otherRoom, otherType));

        List<Map<String, Object>> result = service.filterDevicesForAPI(StorageDevice.DeviceType.FREEZER, 10, true);

        assertEquals(1, result.size());
        assertEquals(1, result.get(0).get("id"));
    }

    @Test
    public void filterDevicesForAPI_withMissingOrUnknownDeviceType_excludesDevice() {
        Map<String, Object> missingType = deviceMap(1, "No Type", null, 10, true);
        Map<String, Object> unknownType = deviceMap(2, "Bad Type", "unknown", 10, true);
        Map<String, Object> matching = deviceMap(3, "Cabinet 1", "cabinet", 10, true);
        when(storageLocationService.getDevicesForAPI(null)).thenReturn(List.of(missingType, unknownType, matching));

        List<Map<String, Object>> result = service.filterDevicesForAPI(StorageDevice.DeviceType.CABINET, null, null);

        assertEquals(1, result.size());
        assertEquals(3, result.get(0).get("id"));
    }

    private static Map<String, Object> deviceMap(Integer id, String name, String deviceType, Integer parentRoomId,
            Boolean active) {
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("name", name);
        map.put("type", "device");
        map.put("deviceType", deviceType);
        map.put("parentRoomId", parentRoomId);
        map.put("active", active);
        return map;
    }
}
