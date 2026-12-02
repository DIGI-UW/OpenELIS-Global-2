package org.openelisglobal.storage.controller;

import static org.junit.Assert.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

public class StorageLocationImportRestControllerTest extends BaseWebContextSensitiveTest {
    private static final String URL = "/rest/storage/locations/import";
    private static final String HEADER = "room,room_code,device,device_code,device_type,shelf,rack,rack_code,box,box_code,box_rows,box_columns";

    private MockMultipartHttpServletRequestBuilder upload(byte[] content) {
        var request = multipart(URL).file(new MockMultipartFile("file", "locations.csv", "text/csv", content));
        var session = new UserSessionData();
        session.setSytemUserId(1);
        request.sessionAttr("userSessionData", session);
        return request;
    }

    @Test
    public void defaultsToDryRun() throws Exception {
        mockMvc.perform(upload((HEADER + "\nIMP-Upload,,,,,,,,,,,\n").getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.dryRun").value(true))
                .andExpect(jsonPath("$.applied").value(false)).andExpect(jsonPath("$.rowsRead").value(1))
                .andExpect(jsonPath("$.created.rooms").value(1)).andExpect(jsonPath("$.created.devices").value(0))
                .andExpect(jsonPath("$.created.shelves").value(0)).andExpect(jsonPath("$.created.racks").value(0))
                .andExpect(jsonPath("$.created.boxes").value(0)).andExpect(jsonPath("$.reused").value(0))
                .andExpect(jsonPath("$.errors.length()").value(0)).andExpect(jsonPath("$.warnings.length()").value(0));
    }

    @Test
    public void returnsValidationErrorsForApply() throws Exception {
        mockMvc.perform(upload((HEADER + "\n,,,,,,,,,,,\n").getBytes(StandardCharsets.UTF_8)).param("dryRun", "false"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.dryRun").value(false))
                .andExpect(jsonPath("$.applied").value(false)).andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].row").value(2)).andExpect(jsonPath("$.errors[0].column").value("room"))
                .andExpect(jsonPath("$.errors[0].message").value("Room is required"));
    }

    @Test
    public void rejectsEmptyMissingAndNonTextFiles() throws Exception {
        mockMvc.perform(multipart(URL)).andExpect(status().isBadRequest());
        for (byte[] bytes : new byte[][] { {}, { (byte) 0xFF }, { 0, 1, 2 } }) {
            mockMvc.perform(upload(bytes)).andExpect(status().isBadRequest());
        }
    }

    @Test
    public void downloadsAnImportableTemplate() throws Exception {
        byte[] template = mockMvc.perform(get(URL + "/template")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"storage-locations-template.csv\""))
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(HEADER, new String(template, StandardCharsets.UTF_8).lines().findFirst().orElseThrow());
        mockMvc.perform(upload(template)).andExpect(status().isOk()).andExpect(jsonPath("$.rowsRead").value(2))
                .andExpect(jsonPath("$.errors.length()").value(0));
    }
}
