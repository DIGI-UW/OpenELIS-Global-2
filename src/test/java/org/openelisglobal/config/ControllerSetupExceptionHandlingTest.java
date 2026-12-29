package org.openelisglobal.config;

import static org.hamcrest.CoreMatchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.coldstorage.controller.FreezerMonitoringExceptionHandler;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.common.rest.BaseRestController;
import org.openelisglobal.program.service.InvalidClinicalAttachmentException;
import org.openelisglobal.sample.valueholder.OrderPriority;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * The status contract of the app-wide advice.
 *
 * <p>
 * AccessDeniedException is a RuntimeException, so before it had a handler of
 * its own the fallback answered every @PreAuthorize denial with 500 - the
 * DispatcherServlet resolves a @ControllerAdvice handler before Spring
 * Security's ExceptionTranslationFilter ever sees the exception. Callers could
 * not tell "you may not do this" from "the server broke".
 */
public class ControllerSetupExceptionHandlingTest {

    static class PriorityForm {
        public OrderPriority priority;
    }

    static class MultiConstraintForm {
        @NotBlank(message = "value is required")
        @Size(min = 3, message = "value must be at least 3 characters")
        public String code;
    }

    @RestController
    static class ThrowingController extends BaseRestController {

        @PostMapping("/priority")
        public String priority(@RequestBody PriorityForm form) {
            return form.priority.name();
        }

        @PostMapping("/multi-constraint")
        public String multiConstraint(@Valid @RequestBody MultiConstraintForm form) {
            return form.code;
        }

        @GetMapping("/denied")
        public String denied() {
            throw new AccessDeniedException("Access is denied");
        }

        @GetMapping("/attachment-invalid")
        public String invalidAttachment() {
            throw new InvalidClinicalAttachmentException();
        }

        @GetMapping("/broken")
        public String broken() {
            throw new RuntimeException("db down");
        }

        @GetMapping("/invalid")
        public String invalid() {
            throw new LIMSRuntimeException("that name is already taken");
        }

        @GetMapping("/refused")
        public String refused() {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "paging.currentPage must name a loaded page");
        }

        @GetMapping("/not-found")
        public String notFound() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "holiday not found");
        }

        @GetMapping("/unauthorized")
        public String unauthorized() {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Not authenticated");
        }

        @GetMapping("/server-error-status")
        public String serverErrorStatus() {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "upstream failed");
        }

        @GetMapping("/bad-argument")
        public String badArgument() {
            throw new IllegalArgumentException("internal parse failure");
        }

        @PostMapping("/fields")
        public String fields(@RequestBody Map<String, Object> body) {
            longField(body, "testId");
            integerField(body, "count");
            dateField(body, "collectedDate");
            return "ok";
        }
    }

    private MockMvc mockMvc;

    @Before
    public void setUp() {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.setMessageInterpolator(new ParameterMessageInterpolator());
        validator.afterPropertiesSet();
        mockMvc = MockMvcBuilders.standaloneSetup(new ThrowingController()).setControllerAdvice(new ControllerSetup())
                .setValidator(validator).build();
    }

    @Test
    public void accessDenied_answers403() throws Exception {
        mockMvc.perform(get("/denied")).andExpect(status().isForbidden()).andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.error").value("Forbidden"));
    }

    @Test
    public void invalidAttachment_answers400WithATranslatableMessageKey() throws Exception {
        mockMvc.perform(get("/attachment-invalid")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.messageKey").value("clinicalAttachment.uploadHint"));
    }

    @Test
    public void plainIllegalArgumentException_still500() throws Exception {
        mockMvc.perform(get("/bad-argument")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500));
    }

    @Test
    public void badLongField_answers400WithMessage() throws Exception {
        mockMvc.perform(post("/fields").contentType(MediaType.APPLICATION_JSON).content("{\"testId\":\"abc\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("testId must be a number"));
    }

    @Test
    public void badIntegerField_answers400WithMessage() throws Exception {
        mockMvc.perform(post("/fields").contentType(MediaType.APPLICATION_JSON).content("{\"count\":\"1.5\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("count must be a whole number"));
    }

    @Test
    public void badDateField_answers400WithMessage() throws Exception {
        mockMvc.perform(
                post("/fields").contentType(MediaType.APPLICATION_JSON).content("{\"collectedDate\":\"20-12-2026\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Bad Request"))
                .andExpect(jsonPath("$.message").value("collectedDate must be an ISO date (yyyy-MM-dd)"));
    }

    @Test
    public void unexpectedRuntimeException_still500() throws Exception {
        mockMvc.perform(get("/broken")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500));
    }

    @Test
    public void limsRuntimeException_still500() throws Exception {
        mockMvc.perform(get("/invalid")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500));
    }

    @Test
    public void unreadableBody_answers400WithATranslatableMessageKey() throws Exception {
        mockMvc.perform(post("/priority").contentType(MediaType.APPLICATION_JSON).content("{\"priority\":\"Routine\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.messageKey").value("error.request.unreadable"));
    }

    @Test
    public void readableBody_isNotRefused() throws Exception {
        mockMvc.perform(post("/priority").contentType(MediaType.APPLICATION_JSON).content("{\"priority\":\"ROUTINE\"}"))
                .andExpect(status().isOk());
    }

    @Test
    public void multipleFieldErrorsOnSameField_answers400WithMergedMessages() throws Exception {
        mockMvc.perform(post("/multi-constraint").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.code", containsString("value is required")))
                .andExpect(jsonPath("$.errors.code", containsString("value must be at least 3 characters")));
    }

    /**
     * The site's message source answers an unknown code with the code itself, so a
     * problem detail resolved through it carried "problemDetail.*" codes instead of
     * the reason the server gave.
     */
    @Test
    public void responseStatusException_keepsItsReasonUnderTheSitesMessageSource() throws Exception {
        StaticMessageSource siteMessages = new StaticMessageSource();
        siteMessages.setUseCodeAsDefaultMessage(true);
        ControllerSetup advice = new ControllerSetup();
        advice.setMessageSource(siteMessages);
        MockMvc withSiteMessages = MockMvcBuilders.standaloneSetup(new ThrowingController()).setControllerAdvice(advice)
                .build();

        withSiteMessages.perform(get("/refused")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("paging.currentPage must name a loaded page"))
                .andExpect(jsonPath("$.title").value("Bad Request"));
    }

    @Test
    public void responseStatusException_badRequest_answers400() throws Exception {
        mockMvc.perform(get("/refused")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("paging.currentPage must name a loaded page"))
                .andExpect(jsonPath("$.title").value("Bad Request"));
    }

    @Test
    public void responseStatusException_notFound_answers404() throws Exception {
        mockMvc.perform(get("/not-found")).andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("holiday not found"))
                .andExpect(jsonPath("$.title").value("Not Found"));
    }

    @Test
    public void responseStatusException_unauthorized_answers401() throws Exception {
        mockMvc.perform(get("/unauthorized")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401)).andExpect(jsonPath("$.detail").value("Not authenticated"))
                .andExpect(jsonPath("$.title").value("Unauthorized"));
    }

    @Test
    public void responseStatusException_serverError_answers500() throws Exception {
        mockMvc.perform(get("/server-error-status")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500)).andExpect(jsonPath("$.detail").value("upstream failed"))
                .andExpect(jsonPath("$.title").value("Internal Server Error"));
    }

    @Test
    public void limsRuntimeException_outsideColdStorage_stillAnswers500WithNoDetail() throws Exception {
        MockMvc withColdStorageAdvice = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new FreezerMonitoringExceptionHandler(), new ControllerSetup()).build();

        withColdStorageAdvice.perform(get("/invalid")).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500)).andExpect(jsonPath("$.message").doesNotExist());
    }
}
