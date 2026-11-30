package org.openelisglobal.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.CharacterEncodingFilter;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * The filter in a Spring Security chain built the way {@link SecurityConfig}
 * builds its chains, in front of a controller that echoes what it was given:
 * markup is refused before the controller, everything else arrives unchanged.
 */
@WebAppConfiguration
@ContextConfiguration(classes = { SecurityFilterChainTest.TestConfig.class })
public class SecurityFilterChainTest extends SecuritySliceMockMvcTest {

    private static final String LAB_NOTE = "onset=2 days, expression (gene) <5, réanalyse à 14h, Ékoué";

    @Test
    public void jsonSave_withLaboratoryText_reachesTheControllerUnchanged() throws Exception {
        String body = "{\"note\":\"" + LAB_NOTE + "\",\"result\":\"<5\",\"titre\":\">1:64\"}";
        mockMvc.perform(post("/echo/json").with(user("tech").roles("RESULTS")).contentType(MediaType.APPLICATION_JSON)
                .content(body.getBytes(StandardCharsets.UTF_8))).andExpect(status().isOk())
                .andExpect(jsonPath("$.note").value(LAB_NOTE)).andExpect(jsonPath("$.result").value("<5"));
    }

    @Test
    public void jsonSave_withMarkup_isRefusedBeforeTheController() throws Exception {
        mockMvc.perform(post("/echo/json").with(user("tech").roles("RESULTS")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"<img src=x onerror=alert(1)>\"}")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.messageKey").value(SecurityFilter.MESSAGE_KEY));
        mockMvc.perform(put("/echo/json").with(user("tech").roles("RESULTS")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"\\u003cscript\\u003ealert(1)\\u003c/script\\u003e\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    public void formSave_withLaboratoryText_reachesTheControllerUnchanged() throws Exception {
        mockMvc.perform(post("/echo/form").with(user("tech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED).param("note", LAB_NOTE)).andExpect(status().isOk())
                .andExpect(content().string(LAB_NOTE));
    }

    @Test
    public void formSave_withMarkup_isRefused() throws Exception {
        mockMvc.perform(post("/echo/form").with(user("tech").roles("RESULTS"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("note", "<a href=\"javascript:alert(1)\">x</a>")).andExpect(status().isBadRequest());
    }

    @Test
    public void upload_keepsTheFileAndReadsOnlyTheFields() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "page.html", "text/html",
                "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(
                multipart("/echo/upload").file(file).param("description", LAB_NOTE).with(user("tech").roles("RESULTS")))
                .andExpect(status().isOk()).andExpect(content().string("25:" + LAB_NOTE));
        mockMvc.perform(multipart("/echo/upload").file(file).param("description", "<svg onload=alert(1)>")
                .with(user("tech").roles("RESULTS"))).andExpect(status().isBadRequest());
    }

    @Test
    public void unauthenticatedRequest_isStoppedByAuthorizationFirst() throws Exception {
        mockMvc.perform(post("/echo/json").contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"<script>alert(1)</script>\"}")).andExpect(status().isUnauthorized());
    }

    @RestController
    static class EchoController {
        @PostMapping(value = "/echo/json", produces = MediaType.APPLICATION_JSON_VALUE)
        public Map<String, Object> json(@RequestBody Map<String, Object> body) {
            return body;
        }

        @PutMapping(value = "/echo/json", produces = MediaType.APPLICATION_JSON_VALUE)
        public Map<String, Object> putJson(@RequestBody Map<String, Object> body) {
            return body;
        }

        @PostMapping(value = "/echo/form", produces = "text/plain;charset=UTF-8")
        public String form(@RequestParam("note") String note) {
            return note;
        }

        @PostMapping(value = "/echo/upload", produces = "text/plain;charset=UTF-8")
        public String upload(@RequestParam("file") MultipartFile file, @RequestParam("description") String description)
                throws Exception {
            return file.getBytes().length + ":" + description;
        }
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    static class TestConfig {
        @Bean
        SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
            CharacterEncodingFilter encoding = new CharacterEncodingFilter();
            encoding.setEncoding("UTF-8");
            encoding.setForceEncoding(true);
            http.addFilterBefore(encoding, CsrfFilter.class);
            SecurityConfig.refuseMarkupInFields(http);
            http.authorizeHttpRequests(auth -> auth.anyRequest().authenticated()).httpBasic(Customizer.withDefaults())
                    .csrf(csrf -> csrf.disable());
            return http.build();
        }

        @Bean
        EchoController echoController() {
            return new EchoController();
        }
    }
}
