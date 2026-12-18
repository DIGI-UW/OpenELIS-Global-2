package org.openelisglobal.accreditation.controller.rest;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hibernate.ObjectNotFoundException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.image.service.ImageService;
import org.openelisglobal.image.valueholder.Image;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

@RunWith(MockitoJUnitRunner.class)
public class AccreditationRestControllerTest {
    @Mock
    private ImageService imageService;

    @InjectMocks
    private AccreditationRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void logo_unknownImageReturnsNotFound() throws Exception {
        when(imageService.get("42")).thenThrow(new ObjectNotFoundException("42", Image.class.getName()));
        mockMvc.perform(get("/rest/accreditation/logo/42")).andExpect(status().isNotFound());
    }

    @Test
    public void logo_missingBytesReturnsNotFound() throws Exception {
        when(imageService.get("42")).thenReturn(new Image());
        mockMvc.perform(get("/rest/accreditation/logo/42")).andExpect(status().isNotFound());
    }

    @Test
    public void logo_returnsStoredBytes() throws Exception {
        Image image = new Image();
        byte[] bytes = { 1, 2, 3 };
        image.setImage(bytes);
        when(imageService.get("42")).thenReturn(image);
        mockMvc.perform(get("/rest/accreditation/logo/42")).andExpect(status().isOk())
                .andExpect(content().bytes(bytes));
    }

    @Test(expected = IllegalStateException.class)
    public void logo_unrelatedFailuresPropagate() {
        when(imageService.get("42")).thenThrow(new IllegalStateException("Storage unavailable"));
        controller.logo("42");
    }
}
