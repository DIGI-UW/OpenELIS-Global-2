package org.openelisglobal.vector.controller.rest;

import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.typeofsample.dao.TypeOfSampleDAO.SampleDomain;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class VectorSampleTypeRestControllerTest {

    @Mock
    private TypeOfSampleService typeOfSampleService;

    @InjectMocks
    private VectorSampleTypeRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    private static TypeOfSample sampleType(String id, String description, boolean active) {
        TypeOfSample type = new TypeOfSample();
        type.setId(id);
        type.setDescription(description);
        type.setActive(active);
        return type;
    }

    @Test
    public void getAllSampleTypes_returnsAllVectorTypesAsJson() throws Exception {
        List<TypeOfSample> types = List.of(sampleType("1", "Mosquito Pool", true),
                sampleType("2", "Larvae Sample", false));
        when(typeOfSampleService.getTypesForDomain(SampleDomain.VECTOR)).thenReturn(types);

        mockMvc.perform(get("/rest/admin/vector/sample-types")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value("1"))
                .andExpect(jsonPath("$[1].id").value("2"));

        verify(typeOfSampleService, times(1)).getTypesForDomain(SampleDomain.VECTOR);
    }

    @Test
    public void getAllSampleTypes_whenEmpty_returnsEmptyArray() throws Exception {
        when(typeOfSampleService.getTypesForDomain(SampleDomain.VECTOR)).thenReturn(List.of());

        mockMvc.perform(get("/rest/admin/vector/sample-types")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$").isArray()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    public void getAllSampleTypes_whenServiceThrows_returns500() throws Exception {
        when(typeOfSampleService.getTypesForDomain(SampleDomain.VECTOR)).thenThrow(new RuntimeException("DB error"));

        mockMvc.perform(get("/rest/admin/vector/sample-types")).andExpect(status().isInternalServerError());
    }

    @Test
    public void getActiveSampleTypes_filtersOutInactiveTypes() throws Exception {
        List<TypeOfSample> types = List.of(sampleType("1", "Mosquito Pool", true),
                sampleType("2", "Larvae Sample", false), sampleType("3", "Trap Catch", true));
        when(typeOfSampleService.getTypesForDomain(SampleDomain.VECTOR)).thenReturn(types);

        mockMvc.perform(get("/rest/admin/vector/sample-types/active")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].id").value("1"))
                .andExpect(jsonPath("$[1].id").value("3"));

        verify(typeOfSampleService, times(1)).getTypesForDomain(SampleDomain.VECTOR);
    }

    @Test
    public void getActiveSampleTypes_whenNoneActive_returnsEmptyArray() throws Exception {
        when(typeOfSampleService.getTypesForDomain(SampleDomain.VECTOR))
                .thenReturn(List.of(sampleType("2", "Larvae Sample", false)));

        mockMvc.perform(get("/rest/admin/vector/sample-types/active")).andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$").isArray()).andExpect(jsonPath("$").isEmpty());
    }

    @Test
    public void getActiveSampleTypes_whenServiceThrows_returns500() throws Exception {
        when(typeOfSampleService.getTypesForDomain(SampleDomain.VECTOR)).thenThrow(new RuntimeException("DB error"));

        mockMvc.perform(get("/rest/admin/vector/sample-types/active")).andExpect(status().isInternalServerError());
    }
}
