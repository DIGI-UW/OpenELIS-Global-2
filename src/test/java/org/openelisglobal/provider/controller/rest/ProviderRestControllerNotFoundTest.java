package org.openelisglobal.provider.controller.rest;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hibernate.ObjectNotFoundException;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.person.service.PersonService;
import org.openelisglobal.person.valueholder.Person;
import org.openelisglobal.provider.service.ProviderService;
import org.openelisglobal.provider.service.ProviderTitleService;
import org.openelisglobal.provider.valueholder.Provider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** A provider or person id nothing carries is a 404, not a server error. */
@RunWith(MockitoJUnitRunner.class)
public class ProviderRestControllerNotFoundTest {

    private static final String MISSING_ID = "999999";

    @Mock
    private ProviderService providerService;
    @Mock
    private PersonService personService;
    @Mock
    private ProviderTitleService providerTitleService;

    @InjectMocks
    private ProviderRestController controller;

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    public void getProvider_serviceThrowsNotFound_returns404() throws Exception {
        when(providerService.get(MISSING_ID))
                .thenThrow(new ObjectNotFoundException(MISSING_ID, Provider.class.getName()));

        mockMvc.perform(get("/rest/Provider/raw/" + MISSING_ID)).andExpect(status().isNotFound());
    }

    @Test
    public void getProvider_serviceReturnsNull_returns404() throws Exception {
        when(providerService.get(MISSING_ID)).thenReturn(null);

        mockMvc.perform(get("/rest/Provider/raw/" + MISSING_ID)).andExpect(status().isNotFound());
    }

    @Test
    public void getPerson_serviceThrowsNotFound_returns404() throws Exception {
        when(personService.get(MISSING_ID))
                .thenThrow(new ObjectNotFoundException(MISSING_ID, Person.class.getName()));

        mockMvc.perform(get("/rest/Provider/Person/" + MISSING_ID)).andExpect(status().isNotFound());
    }

    @Test
    public void getPerson_serviceReturnsNull_returns404() throws Exception {
        when(personService.get(MISSING_ID)).thenReturn(null);

        mockMvc.perform(get("/rest/Provider/Person/" + MISSING_ID)).andExpect(status().isNotFound());
    }
}
