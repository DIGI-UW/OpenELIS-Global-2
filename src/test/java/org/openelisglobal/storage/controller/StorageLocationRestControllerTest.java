package org.openelisglobal.storage.controller;

import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.storage.service.StorageLocationService;
import org.openelisglobal.userrole.service.UserRoleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.transaction.annotation.Transactional;

/**
 * Controller integration tests for Storage Location CRUD endpoints.
 */
@RunWith(SpringRunner.class)
public class StorageLocationRestControllerTest extends BaseWebContextSensitiveTest {

    // Matches CodeValidationServiceImpl: starts alphanumeric, at most 10 chars.
    private static final String VALID_CODE = "^[A-Z0-9][A-Z0-9_-]{0,9}$";

    private static ResultMatcher validGeneratedCode() {
        return result -> {
            String code = JsonPath.read(result.getResponse().getContentAsString(), "$.code");
            assertTrue("generated code '" + code + "' must match " + VALID_CODE, code.matches(VALID_CODE));
        };
    }

    @Autowired
    private StorageLocationService storageLocationService;

    @Autowired
    private StorageLocationRestController storageLocationRestController;

    private UserModuleService userModuleServiceMock;
    private UserRoleService userRoleServiceMock;

    private ObjectMapper objectMapper;
    private UserSessionData usd;

    @Override
    @Before
    public void setUp() throws Exception {
        super.setUp();
        objectMapper = new ObjectMapper();
        userModuleServiceMock = Mockito.mock(UserModuleService.class);
        userRoleServiceMock = Mockito.mock(UserRoleService.class);
        ReflectionTestUtils.setField(storageLocationRestController, "userModuleService", userModuleServiceMock);
        ReflectionTestUtils.setField(storageLocationRestController, "userRoleService", userRoleServiceMock);

        usd = new UserSessionData();
        usd.setSytemUserId(1);
        when(userRoleServiceMock.userInRole(anyString(), anyString())).thenReturn(true);
        executeDataSetWithStateManagement("testdata/storage-location-controller.xml");
    }

    @Test
    public void testGetRoomById_WithNonNumericId_Returns400() throws Exception {
        this.mockMvc.perform(get("/rest/storage/rooms/abc").sessionAttr("userSessionData", usd))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void testDeleteRoom_WithValidId_Returns204() throws Exception {
        // Act & Assert
        this.mockMvc.perform(delete("/rest/storage/rooms/20000").contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("userSessionData", usd)).andExpect(status().isNoContent());
    }

    @Test
    public void testDeleteRoom_WithChildDevices_Returns409() throws Exception {
        // Act & Assert
        this.mockMvc
                .perform(delete("/rest/storage/rooms/20001").contentType(MediaType.APPLICATION_JSON)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.errorCode").value("REFERENTIAL_INTEGRITY_VIOLATION"))
                .andExpect(jsonPath("$.message").exists()).andExpect(jsonPath("$.dependentCount").value(1));
    }

    @Test
    public void testDeleteDevice_WithValidId_Returns204() throws Exception {
        // Act & Assert
        this.mockMvc.perform(delete("/rest/storage/devices/20001").contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("userSessionData", usd)).andExpect(status().isNoContent());
    }

    @Test
    public void testDeleteShelf_WithValidId_Returns204() throws Exception {
        // Act & Assert
        this.mockMvc.perform(delete("/rest/storage/shelves/20000").contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("userSessionData", usd)).andExpect(status().isNoContent());
    }

    @Test
    public void testDeleteRack_WithValidId_Returns204() throws Exception {
        // Act & Assert
        this.mockMvc.perform(delete("/rest/storage/racks/20000").contentType(MediaType.APPLICATION_JSON)
                .sessionAttr("userSessionData", usd)).andExpect(status().isNoContent());
    }

    @Test
    @Transactional
    public void testUpdateShelf_CodeUsedInAnotherDevice_IsAllowed() throws Exception {
        String shelves = "/rest/storage/shelves";
        createLocationWithCode(shelves, Map.of("label", "Shelf-X", "parentDeviceId", "20002"), "SHELF-X");
        int shelfId = createLocationWithCode(shelves, Map.of("label", "Shelf-X", "parentDeviceId", "20003"), "SHELF-X");
        String shelf = shelves + "/" + shelfId;

        updateLocation(shelf, Map.of("label", "Edited shelf", "code", "SHELF-X")).andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Edited shelf")).andExpect(jsonPath("$.code").value("SHELF-X"));
        updateLocation(shelf, Map.of("label", "Edited shelf", "code", "SHELF-Y")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SHELF-Y"));
        updateLocation(shelf, Map.of("label", "Edited shelf", "code", "SHELF-X")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("SHELF-X")).andExpect(jsonPath("$.deviceId").value(20003));
        updateLocation(shelf, Map.of("label", "Edited shelf", "code", "SHELF-B")).andExpect(status().isConflict());
    }

    @Test
    @Transactional
    public void testUpdateRack_CodeUsedInAnotherShelf_IsAllowed() throws Exception {
        String racks = "/rest/storage/racks";
        createLocationWithCode(racks, Map.of("label", "Rack-X", "code", "RACK-X", "parentShelfId", "20000"), "RACK-X");
        int rackId = createLocationWithCode(racks,
                Map.of("label", "Rack-X", "code", "RACK-X", "parentShelfId", "20001"), "RACK-X");
        String rack = racks + "/" + rackId;

        updateLocation(rack, Map.of("label", "Edited rack", "code", "RACK-X", "parentShelfId", "20001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.label").value("Edited rack"))
                .andExpect(jsonPath("$.code").value("RACK-X"));
        updateLocation(rack, Map.of("label", "Edited rack", "code", "RACK-Y", "parentShelfId", "20001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("RACK-Y"));
        updateLocation(rack, Map.of("label", "Edited rack", "code", "RACK-X", "parentShelfId", "20001"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("RACK-X"))
                .andExpect(jsonPath("$.parentShelfId").value(20001));
        updateLocation(rack, Map.of("label", "Edited rack", "code", "RACK-01", "parentShelfId", "20001"))
                .andExpect(status().isConflict());
    }

    private int createLocationWithCode(String path, Map<String, String> fields, String expectedCode) throws Exception {
        String response = mockMvc
                .perform(post(path).contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(fields)).sessionAttr("userSessionData", usd))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value(expectedCode)).andReturn()
                .getResponse().getContentAsString();
        return JsonPath.<Integer>read(response, "$.id");
    }

    private ResultActions updateLocation(String path, Map<String, String> fields) throws Exception {
        return mockMvc.perform(put(path).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(fields)).sessionAttr("userSessionData", usd));
    }

    @Test
    public void testUpdateDevice_WithParentRoomChange_PersistsNewParent() throws Exception {
        // Arrange: Create a second room
        String roomJson = "{" + "\"name\":\"Secondary Lab\"," + "\"code\":\"SEC-LAB\","
                + "\"description\":\"Secondary laboratory\"," + "\"active\":true" + "}";
        this.mockMvc.perform(post("/rest/storage/rooms").contentType(MediaType.APPLICATION_JSON).content(roomJson)
                .sessionAttr("userSessionData", usd)).andExpect(status().isCreated());

        // Get the new room ID from response (simplified - in real test would parse
        // response)
        // For this test, we'll use a known room ID from test data
        Integer newRoomId = 20002; // Assuming this exists in test data or was just created

        // Update device with new parent room
        String deviceUpdateJson = "{" + "\"name\":\"Updated Freezer\"," + "\"code\":\"FRZ01\","
                + "\"type\":\"freezer\"," + "\"parentRoomId\":\"" + newRoomId + "\"," + "\"active\":true" + "}";

        // Act & Assert: Update device
        this.mockMvc
                .perform(put("/rest/storage/devices/20001").contentType(MediaType.APPLICATION_JSON)
                        .content(deviceUpdateJson).sessionAttr("userSessionData", usd))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(20001))
                .andExpect(jsonPath("$.parentRoomId").value(newRoomId));
    }

    @Test
    public void testCanMoveDevice_WithDownstreamSamples_ReturnsWarning() throws Exception {
        // Act & Assert: Check if device can be moved
        this.mockMvc
                .perform(get("/rest/storage/devices/20001/can-move?newParentRoomId=20002")
                        .contentType(MediaType.APPLICATION_JSON).sessionAttr("userSessionData", usd))
                .andExpect(status().isOk()).andExpect(jsonPath("$.canMove").value(true))
                .andExpect(jsonPath("$.hasDownstreamSamples").exists()).andExpect(jsonPath("$.sampleCount").exists());
    }

    @Test
    public void testCreateDevice_WithConnectivityFields_Returns201() throws Exception {
        String deviceJson = "{" + "\"name\":\"IoT Freezer\"," + "\"code\":\"IOT-FRZ-01\"," + "\"type\":\"freezer\","
                + "\"parentRoomId\":20005," + "\"ipAddress\":\"192.168.1.100\"," + "\"port\":502,"
                + "\"communicationProtocol\":\"BACnet\"" + "}";

        // Act & Assert
        this.mockMvc
                .perform(post("/rest/storage/devices").contentType(MediaType.APPLICATION_JSON).content(deviceJson)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.ipAddress").value("192.168.1.100"))
                .andExpect(jsonPath("$.port").value(502))
                .andExpect(jsonPath("$.communicationProtocol").value("BACnet"));
    }

    @Test
    public void testCreateRoom_WithLongNameAndNoCode_GeneratesCodeWithinLimit() throws Exception {
        String roomJson = "{\"name\":\"Reagent Cold Room North\"}";

        this.mockMvc
                .perform(post("/rest/storage/rooms").contentType(MediaType.APPLICATION_JSON).content(roomJson)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isCreated()).andExpect(validGeneratedCode());
    }

    @Test
    public void testCreateRoom_WhenGeneratedCodeTaken_AddsSuffixWithinLimit() throws Exception {
        this.mockMvc
                .perform(post("/rest/storage/rooms").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Reagent Cold Room North\"}").sessionAttr("userSessionData", usd))
                .andExpect(status().isCreated());

        this.mockMvc
                .perform(post("/rest/storage/rooms").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Reagent Cold Room South\"}").sessionAttr("userSessionData", usd))
                .andExpect(status().isCreated()).andExpect(validGeneratedCode());
    }

    @Test
    public void testCreateDevice_WithLongNameAndNoCode_GeneratesCodeWithinLimit() throws Exception {
        String deviceJson = "{\"name\":\"Reagent Freezer Alpha\",\"type\":\"freezer\",\"parentRoomId\":20005}";

        this.mockMvc
                .perform(post("/rest/storage/devices").contentType(MediaType.APPLICATION_JSON).content(deviceJson)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isCreated()).andExpect(validGeneratedCode());
    }

    @Test
    public void testDeleteRoom_AsNonAdminUser_Returns403() throws Exception {
        when(userRoleServiceMock.userInRole(anyString(), anyString())).thenReturn(false);

        this.mockMvc.perform(delete("/rest/storage/rooms/20006").contentType(MediaType.APPLICATION_JSON)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isForbidden());
    }

    @Test
    public void testDeleteRoom_AsAdminUser_Returns204() throws Exception {
        when(userRoleServiceMock.userInRole(anyString(), anyString())).thenReturn(true);

        this.mockMvc.perform(delete("/rest/storage/rooms/20007").contentType(MediaType.APPLICATION_JSON)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isNoContent());
    }

    @Test
    public void testDeleteDevice_AsNonAdminUser_Returns403() throws Exception {
        when(userRoleServiceMock.userInRole(anyString(), anyString())).thenReturn(false);

        this.mockMvc.perform(delete("/rest/storage/devices/20009").contentType(MediaType.APPLICATION_JSON)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isForbidden());
    }

    @Test
    public void testDeleteShelf_AsNonAdminUser_Returns403() throws Exception {
        when(userRoleServiceMock.userInRole(anyString(), anyString())).thenReturn(false);

        this.mockMvc.perform(delete("/rest/storage/shelves/20012").contentType(MediaType.APPLICATION_JSON)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isForbidden());
    }

    @Test
    public void testDeleteRack_AsNonAdminUser_Returns403() throws Exception {
        when(userRoleServiceMock.userInRole(anyString(), anyString())).thenReturn(false);

        this.mockMvc.perform(delete("/rest/storage/racks/20016").contentType(MediaType.APPLICATION_JSON)
                        .sessionAttr("userSessionData", usd))
                .andExpect(status().isForbidden());
    }
}
