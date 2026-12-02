package org.openelisglobal.accreditation.controller.rest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hibernate.ObjectNotFoundException;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.accreditation.service.AccreditingBodyService;
import org.openelisglobal.accreditation.service.TestAccreditationService;
import org.openelisglobal.common.service.servlet.reports.LogoUploadService;
import org.openelisglobal.image.service.ImageService;
import org.openelisglobal.image.valueholder.Image;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The accreditation logo endpoint answers 404, not 500, for an image id that
 * does not exist. (The integration test context does not load the accreditation
 * controllers, so this uses a standalone setup.)
 */
public class AccreditationLogoRestControllerTest {

    private static final byte[] PNG_SIGNATURE = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0, 0, 0, 0 };

    private ImageService imageService;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        imageService = mock(ImageService.class);
        AccreditationRestController controller = new AccreditationRestController(mock(AccreditingBodyService.class),
                mock(TestAccreditationService.class), imageService, mock(LogoUploadService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void logo_unknownImageId_returns404() throws Exception {
        // As BaseObjectServiceImpl.get does for a missing row.
        when(imageService.get("99997")).thenThrow(new ObjectNotFoundException("99997", Image.class.getName()));

        mockMvc.perform(get("/rest/accreditation/logo/99997")).andExpect(status().isNotFound());
    }

    @Test
    public void logo_storedImage_returnsItsBytes() throws Exception {
        Image image = new Image();
        image.setId("5");
        image.setImage(PNG_SIGNATURE);
        when(imageService.get("5")).thenReturn(image);

        mockMvc.perform(get("/rest/accreditation/logo/5")).andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_PNG)).andExpect(content().bytes(PNG_SIGNATURE));
    }
}
