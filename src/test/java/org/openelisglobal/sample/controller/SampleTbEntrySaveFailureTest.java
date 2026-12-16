package org.openelisglobal.sample.controller;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.openelisglobal.sample.form.SampleTbEntryForm;
import org.openelisglobal.sample.service.TbSampleService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.Errors;
import org.springframework.validation.Validator;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

/**
 * OGC-1738: a TB order the server does not save, whether the validation or the
 * database refuses it, comes back on the TB page with what the user entered and
 * the reason, instead of the home page or an error page with the order gone.
 */
public class SampleTbEntrySaveFailureTest extends BaseWebContextSensitiveTest {

    private static final String TB_PAGE_BODY = "/pages/sample/sampleTbAdd.jsp";

    @Autowired
    private AutowireCapableBeanFactory beanFactory;

    @Autowired
    @Qualifier("mvcValidator")
    private Validator mvcValidator;

    @After
    public void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    public void anOrderTheValidationRefusesComesBackOnTheTbPageWithTheEnteredValuesAndTheReason() {
        SampleTbEntryController controller = beanFactory.createBean(SampleTbEntryController.class);
        TbSampleService tbSamples = mock(TbSampleService.class);
        ReflectionTestUtils.setField(controller, "tbSampleService", tbSamples);
        MockHttpServletRequest request = signedInRequest();
        SampleTbEntryForm entered = new SampleTbEntryForm();
        entered.setPatientLastName("Walk1738");
        entered.setPatientPhone("#1738");
        entered.setPatientGender("M");
        entered.setTbSpecimenNature("53");
        entered.setSelectedTbMethod("2127");
        entered.setNewSelectedTests(List.of("672"));
        BindingResult result = new BeanPropertyBindingResult(entered, "form");
        mvcValidator.validate(entered, result);

        ModelAndView page = controller.postTbSampleEntryByProject(request, entered, result,
                new RedirectAttributesModelMap());

        assertEquals(TB_PAGE_BODY, request.getAttribute("bodyFragment"));
        assertEquals(MessageUtil.getMessage("add.tb.sample.title"),
                request.getAttribute(IActionConstants.PAGE_SUBTITLE_KEY));
        SampleTbEntryForm form = (SampleTbEntryForm) page.getModel().get("form");
        assertEquals("Walk1738", form.getPatientLastName());
        assertEquals("53", form.getTbSpecimenNature());
        assertEquals("2127", form.getSelectedTbMethod());
        assertEquals(List.of("672"), form.getNewSelectedTests());
        assertNotNull("the order reasons to choose from", form.getTbOrderReasons());
        assertNotNull("the analysis methods to choose from", form.getTbDiagnosticMethods());
        Errors errors = (Errors) request.getAttribute(Constants.REQUEST_ERRORS);
        assertTrue("the reason is shown with the order", errors.hasFieldErrors("patientPhone"));
        verify(tbSamples, never()).persistTbData(any(SampleTbEntryForm.class), any(HttpServletRequest.class));
    }

    @Test
    public void anOrderTheDatabaseRefusesComesBackOnTheTbPageWithItsListsAndTheReason() {
        SampleTbEntryController controller = beanFactory.createBean(SampleTbEntryController.class);
        TbSampleService tbSamples = mock(TbSampleService.class);
        when(tbSamples.persistTbData(any(SampleTbEntryForm.class), any(HttpServletRequest.class)))
                .thenThrow(new DataIntegrityViolationException("value too long for type character varying(255)"));
        ReflectionTestUtils.setField(controller, "tbSampleService", tbSamples);
        MockHttpServletRequest request = signedInRequest();
        SampleTbEntryForm entered = new SampleTbEntryForm();
        entered.setPatientLastName("Walker");
        entered.setNewSelectedTests(List.of("672"));

        ModelAndView page = controller.postTbSampleEntryByProject(request, entered,
                new BeanPropertyBindingResult(entered, "form"), new RedirectAttributesModelMap());

        assertEquals(TB_PAGE_BODY, request.getAttribute("bodyFragment"));
        SampleTbEntryForm form = (SampleTbEntryForm) page.getModel().get("form");
        assertEquals("Walker", form.getPatientLastName());
        assertEquals(List.of("672"), form.getNewSelectedTests());
        assertNotNull("the order reasons to choose from", form.getTbOrderReasons());
        assertNotNull("the sample types to choose from", form.getTbSpecimenNatures());
        Errors errors = (Errors) request.getAttribute(Constants.REQUEST_ERRORS);
        assertEquals("sample.tb.save.failed", errors.getGlobalError().getCode());
    }

    @Test
    public void aValueLongerThanItsColumnIsRefusedOnItsFieldBeforeTheSave() {
        String over255 = "a".repeat(256);
        SampleTbEntryForm entered = new SampleTbEntryForm();
        entered.setPatientFirstName(over255);
        entered.setPatientLastName(over255);
        entered.setProviderFirstName(over255);
        entered.setProviderLastName(over255);
        entered.setPatientPhone("1".repeat(256));
        entered.setPatientAddress(over255);
        entered.setTbSubjectNumber("A".repeat(256));
        entered.setTbFollowupPeriodLine1("a".repeat(501));
        entered.setTbFollowupPeriodLine2("a".repeat(501));
        BindingResult result = new BeanPropertyBindingResult(entered, "form");

        mvcValidator.validate(entered, result);

        List<String> notRefused = new ArrayList<>();
        for (String field : List.of("patientFirstName", "patientLastName", "providerFirstName", "providerLastName",
                "patientPhone", "patientAddress", "tbSubjectNumber", "tbFollowupPeriodLine1",
                "tbFollowupPeriodLine2")) {
            if (!result.hasFieldErrors(field)) {
                notRefused.add(field);
            }
        }
        assertEquals("fields whose overlong value would reach the database", List.of(), notRefused);
        SampleTbEntryForm fitting = new SampleTbEntryForm();
        fitting.setPatientAddress("a".repeat(255));
        fitting.setTbFollowupPeriodLine1("a".repeat(500));
        BindingResult fittingResult = new BeanPropertyBindingResult(fitting, "form");
        mvcValidator.validate(fitting, fittingResult);
        assertFalse(fittingResult.hasFieldErrors("patientAddress"));
        assertFalse(fittingResult.hasFieldErrors("tbFollowupPeriodLine1"));
    }

    private static MockHttpServletRequest signedInRequest() {
        UserSessionData user = new UserSessionData();
        user.setSytemUserId(Integer.parseInt(TEST_SYS_USER_ID));
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(IActionConstants.USER_SESSION_DATA, user);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/MicrobiologyTb");
        request.setSession(session);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return request;
    }
}
