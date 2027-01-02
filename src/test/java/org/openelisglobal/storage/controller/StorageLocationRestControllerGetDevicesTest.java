package org.openelisglobal.storage.controller;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.storage.service.StorageDashboardService;
import org.openelisglobal.storage.service.StorageLocationService;
import org.openelisglobal.storage.valueholder.StorageDevice;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class StorageLocationRestControllerGetDevicesTest {

    @Mock
    private StorageLocationService storageLocationService;

    @Mock
    private StorageDashboardService storageDashboardService;

    @InjectMocks
    private StorageLocationRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getDevices_withLowercaseType_parsesDeviceTypeAndFilters() throws Exception {
        Map<String, Object> freezer = Map.of("id", 1, "name", "Freezer -80C", "type", "device", "deviceType",
                "freezer");
        when(storageDashboardService.filterDevicesForAPI(StorageDevice.DeviceType.FREEZER, null, null))
                .thenReturn(List.of(freezer));

        mockMvc.perform(get("/rest/storage/devices").param("type", "freezer")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].deviceType").value("freezer"));

        verify(storageDashboardService).filterDevicesForAPI(StorageDevice.DeviceType.FREEZER, null, null);
    }

    @Test
    public void getDevices_withUppercaseType_parsesDeviceTypeAndFilters() throws Exception {
        Map<String, Object> fridge = Map.of("id", 2, "name", "Fridge 4C", "type", "device", "deviceType",
                "refrigerator");
        when(storageDashboardService.filterDevicesForAPI(StorageDevice.DeviceType.REFRIGERATOR, null, null))
                .thenReturn(List.of(fridge));

        mockMvc.perform(get("/rest/storage/devices").param("type", "REFRIGERATOR")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(2));

        verify(storageDashboardService).filterDevicesForAPI(StorageDevice.DeviceType.REFRIGERATOR, null, null);
    }

    @Test
    public void getDevices_withBlankType_returnsAllDevicesWithoutError() throws Exception {
        Map<String, Object> freezer = Map.of("id", 1, "name", "Freezer -80C", "type", "device", "deviceType",
                "freezer");
        when(storageLocationService.getDevicesForAPI(null)).thenReturn(List.of(freezer));

        mockMvc.perform(get("/rest/storage/devices").param("type", "   ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(1));

        verify(storageLocationService).getDevicesForAPI(null);
    }
}
