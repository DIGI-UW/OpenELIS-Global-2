package org.openelisglobal.organization.controller.rest;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.handler;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;
import org.openelisglobal.address.service.AddressPartService;
import org.openelisglobal.address.service.OrganizationAddressService;
import org.openelisglobal.address.valueholder.AddressPart;
import org.openelisglobal.citystatezip.service.CityStateZipService;
import org.openelisglobal.common.services.DisplayListService;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.dataexchange.fhir.service.FhirTransformService;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.login.dao.UserModuleService;
import org.openelisglobal.organization.service.OrganizationExportService;
import org.openelisglobal.organization.service.OrganizationService;
import org.openelisglobal.organization.service.OrganizationTypeService;
import org.openelisglobal.security.SecuritySliceMockMvcTest;
import org.openelisglobal.spring.util.SpringContext;
import org.openelisglobal.view.PageBuilderService;
import org.springframework.beans.factory.FactoryBean;
import org.springframework.beans.factory.config.AbstractFactoryBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.junit4.rules.SpringClassRule;
import org.springframework.test.context.junit4.rules.SpringMethodRule;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.validation.Validator;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@RunWith(Parameterized.class)
@WebAppConfiguration
@ContextConfiguration(classes = OrganizationWriteSecurityTest.TestConfig.class)
public class OrganizationWriteSecurityTest extends SecuritySliceMockMvcTest {
    @ClassRule
    public static final SpringClassRule SPRING_CLASS_RULE = new SpringClassRule();

    @Rule
    public final SpringMethodRule springMethodRule = new SpringMethodRule();

    private record Endpoint(String path, String body, Class<?> controller) {
        @Override
        public String toString() {
            return "POST " + path;
        }
    }

    private final Endpoint endpoint;

    public OrganizationWriteSecurityTest(Endpoint endpoint) {
        this.endpoint = endpoint;
    }

    @Parameterized.Parameters(name = "{0}")
    public static List<Endpoint> endpoints() {
        return List.of(new Endpoint("/rest/Organization?ID=1&startingRecNo=1",
                "{\"organizationName\":\"Lab\",\"organizationLocalAbbreviation\":\"L\",\"mlsLabFlag\":\"N\",\"state\":\"S\",\"zipCode\":\"1\",\"isActive\":\"Y\",\"mlsSentinelLabFlag\":\"N\",\"selectedTypes\":[]}",
                OrganizationRestController.class),
                new Endpoint("/rest/DeleteOrganization?ID=1", "{}", OrganizationMenuRestController.class));
    }

    private MockHttpServletRequestBuilder write() {
        return post(endpoint.path()).contentType(MediaType.APPLICATION_JSON).content(endpoint.body());
    }

    private Object displayLists;

    // The delete handler refreshes the cached organization lists afterwards.
    @Before
    public void stubDisplayLists() {
        displayLists = ReflectionTestUtils.getField(DisplayListService.class, "instance");
        ReflectionTestUtils.setField(DisplayListService.class, "instance", mock(DisplayListService.class));
    }

    @After
    public void restoreDisplayLists() {
        ReflectionTestUtils.setField(DisplayListService.class, "instance", displayLists);
    }

    @Test
    public void unauthenticatedReturns401() throws Exception {
        mockMvc.perform(write()).andExpect(status().isUnauthorized());
    }

    @Test
    public void receptionReturns403() throws Exception {
        mockMvc.perform(write().with(user("reception").roles("RECEPTION"))).andExpect(status().isForbidden());
    }

    @Test
    public void adminPassesSecurity() throws Exception {
        mockMvc.perform(write().with(user("admin").roles("ADMIN")))
                .andExpect(handler().handlerType(endpoint.controller())).andExpect(status().isOk());
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @EnableMethodSecurity(prePostEnabled = true)
    static class TestConfig implements WebMvcConfigurer {
        // Without EL on the classpath the default validator has no target.
        @Override
        public Validator getValidator() {
            LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
            validator.setMessageInterpolator(new ParameterMessageInterpolator());
            return validator;
        }

        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults())
                    .csrf(csrf -> csrf.disable());
            return http.build();
        }

        @Bean
        OrganizationService organizationService() {
            return mock(OrganizationService.class);
        }

        @Bean
        OrganizationAddressService organizationAddressService() {
            return mock(OrganizationAddressService.class);
        }

        @Bean
        CityStateZipService cityStateZipService() {
            return mock(CityStateZipService.class);
        }

        @Bean
        OrganizationTypeService organizationTypeService() {
            return mock(OrganizationTypeService.class);
        }

        @Bean
        DictionaryService dictionaryService() {
            return mock(DictionaryService.class);
        }

        @Bean
        FhirTransformService fhirTransformService() {
            return mock(FhirTransformService.class);
        }

        @Bean
        OrganizationExportService organizationExportService() {
            return mock(OrganizationExportService.class);
        }

        @Bean
        UserModuleService userModuleService() {
            return mock(UserModuleService.class);
        }

        @Bean
        PageBuilderService pageBuilderService() {
            return mock(PageBuilderService.class);
        }

        // The controller needs the address parts its form fields use.
        @Bean
        AddressPartService addressPartService() {
            AddressPartService service = mock(AddressPartService.class);
            when(service.getAll()).thenReturn(List.of(addressPart("1", "commune"), addressPart("2", "village")));
            return service;
        }

        private static AddressPart addressPart(String id, String name) {
            AddressPart part = new AddressPart();
            part.setId(id);
            part.setPartName(name);
            return part;
        }

        // The controller reads the form-field settings when its class loads.
        @Bean
        SpringContext springContext() {
            return new SpringContext();
        }

        // A factory bean's product is not autowired, so the mock needs none of
        // the configuration's own services.
        @Bean
        FactoryBean<DefaultConfigurationProperties> configurationProperties() {
            return new AbstractFactoryBean<>() {
                @Override
                public Class<?> getObjectType() {
                    return DefaultConfigurationProperties.class;
                }

                @Override
                protected DefaultConfigurationProperties createInstance() {
                    return mock(DefaultConfigurationProperties.class);
                }
            };
        }

        @Bean
        OrganizationRestController organizationRestController(SpringContext springContext,
                DefaultConfigurationProperties configurationProperties, AddressPartService addressPartService) {
            return new OrganizationRestController(addressPartService);
        }

        @Bean
        OrganizationMenuRestController organizationMenuRestController() {
            return new OrganizationMenuRestController();
        }
    }
}
