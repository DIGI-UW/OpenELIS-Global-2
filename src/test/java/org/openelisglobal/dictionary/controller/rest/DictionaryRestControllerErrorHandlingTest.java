package org.openelisglobal.dictionary.controller.rest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.hibernate.StaleObjectStateException;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.action.IActionConstants;
import org.openelisglobal.common.exception.LIMSDuplicateRecordException;
import org.openelisglobal.common.exception.LIMSFrozenRecordException;
import org.openelisglobal.common.exception.LIMSRuntimeException;
import org.openelisglobal.dictionary.form.DictionaryForm;
import org.openelisglobal.dictionary.service.DictionaryService;
import org.openelisglobal.dictionary.validator.DictionaryFormValidator;
import org.openelisglobal.dictionary.valueholder.Dictionary;
import org.openelisglobal.dictionarycategory.service.DictionaryCategoryService;
import org.openelisglobal.dictionarycategory.valueholder.DictionaryCategory;
import org.openelisglobal.dictionaryterminology.service.DictionaryTerminologyMappingService;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.login.valueholder.UserSessionData;
import org.springframework.context.support.ReloadableResourceBundleMessageSource;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.BindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.support.SessionStatus;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;

@RunWith(MockitoJUnitRunner.class)
public class DictionaryRestControllerErrorHandlingTest {

    @Mock
    private DictionaryFormValidator formValidator;
    @Mock
    private DictionaryService dictionaryService;
    @Mock
    private DictionaryCategoryService dictionaryCategoryService;
    @Mock
    private DictionaryTerminologyMappingService answerTerminology;

    @InjectMocks
    private DictionaryRestController controller;

    private Object originalMessageUtil;
    private MockHttpServletRequest request;

    @Before
    public void setUp() {
        originalMessageUtil = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        ReloadableResourceBundleMessageSource messageSource = new ReloadableResourceBundleMessageSource();
        messageSource.setBasename("classpath:languages/message");
        messageSource.setDefaultEncoding("UTF-8");
        messageSource.setUseCodeAsDefaultMessage(true);
        MessageUtil.setMessageSource(messageSource);

        request = new MockHttpServletRequest();
        MockHttpSession session = new MockHttpSession();
        UserSessionData usd = new UserSessionData();
        usd.setSytemUserId(7);
        session.setAttribute(IActionConstants.USER_SESSION_DATA, usd);
        request.setSession(session);
        ReflectionTestUtils.setField(controller, "request", request);

        DictionaryCategory category = new DictionaryCategory();
        category.setId("1");
        when(dictionaryCategoryService.get("1")).thenReturn(category);
    }

    @After
    public void tearDown() {
        ReflectionTestUtils.setField(MessageUtil.class, "instance", originalMessageUtil);
    }

    @Test
    @SuppressWarnings("unchecked")
    public void showUpdateDictionary_returns400WithDuplicateErrorOnDirectDuplicateException() throws Exception {
        when(answerTerminology.saveAnswer(any(Dictionary.class), any(), anyBoolean()))
                .thenThrow(new LIMSDuplicateRecordException("Duplicate record exists"));

        DictionaryForm form = newForm();
        BindingResult result = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<?> response = controller.showUpdateDictionary(request, form, result, mock(SessionStatus.class),
                new RedirectAttributesModelMap());

        assertEquals(400, response.getStatusCode().value());
        List<ObjectError> errors = (List<ObjectError>) response.getBody();
        assertTrue(errors.stream().anyMatch(e -> "errors.DuplicateRecord.activate".equals(e.getCode())));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void showUpdateDictionary_returns400WithFrozenErrorOnDirectFrozenException() throws Exception {
        when(answerTerminology.saveAnswer(any(Dictionary.class), any(), anyBoolean()))
                .thenThrow(new LIMSFrozenRecordException("Dictionary entry is referenced"));

        DictionaryForm form = newForm();
        BindingResult result = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<?> response = controller.showUpdateDictionary(request, form, result, mock(SessionStatus.class),
                new RedirectAttributesModelMap());

        assertEquals(400, response.getStatusCode().value());
        List<ObjectError> errors = (List<ObjectError>) response.getBody();
        assertTrue(errors.stream().anyMatch(e -> "errors.FrozenRecord".equals(e.getCode())));
        assertEquals("true", request.getAttribute(IActionConstants.RECORD_FROZEN_EDIT_DISABLED_KEY));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void showUpdateDictionary_returns400WithOptimisticLockErrorOnStaleObjectCause() throws Exception {
        when(answerTerminology.saveAnswer(any(Dictionary.class), any(), anyBoolean()))
                .thenThrow(new LIMSRuntimeException("stale", new StaleObjectStateException("Dictionary", "1")));

        DictionaryForm form = newForm();
        BindingResult result = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<?> response = controller.showUpdateDictionary(request, form, result, mock(SessionStatus.class),
                new RedirectAttributesModelMap());

        assertEquals(400, response.getStatusCode().value());
        List<ObjectError> errors = (List<ObjectError>) response.getBody();
        assertTrue(errors.stream().anyMatch(e -> "errors.OptimisticLockException".equals(e.getCode())));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void showUpdateDictionary_returns400WithUpdateErrorOnGenericLimsRuntimeException() throws Exception {
        when(answerTerminology.saveAnswer(any(Dictionary.class), any(), anyBoolean()))
                .thenThrow(new LIMSRuntimeException("unexpected failure"));

        DictionaryForm form = newForm();
        BindingResult result = new BeanPropertyBindingResult(form, "form");

        ResponseEntity<?> response = controller.showUpdateDictionary(request, form, result, mock(SessionStatus.class),
                new RedirectAttributesModelMap());

        assertEquals(400, response.getStatusCode().value());
        List<ObjectError> errors = (List<ObjectError>) response.getBody();
        assertTrue(errors.stream().anyMatch(e -> "errors.UpdateException".equals(e.getCode())));
    }

    private DictionaryForm newForm() {
        DictionaryForm form = new DictionaryForm();
        form.setId("0");
        form.setSelectedDictionaryCategoryId("1");
        form.setDictEntry("Positive");
        form.setIsActive("Y");
        return form;
    }
}
