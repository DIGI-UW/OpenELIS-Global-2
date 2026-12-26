package org.openelisglobal.dictionary.controller.rest;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

public class DictionaryMenuRestControllerUnitTest {

    private final DictionaryMenuRestController controller = new DictionaryMenuRestController();

    @Test
    public void showDeleteDictionary_shouldReturnBadRequest_whenIdIsNull() {
        ResponseEntity<?> response = controller.showDeleteDictionary(new MockHttpServletRequest(), null);
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    public void showDeleteDictionary_shouldReturnBadRequest_whenIdIsEmpty() {
        ResponseEntity<?> response = controller.showDeleteDictionary(new MockHttpServletRequest(), "");
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }

    @Test
    public void showDeleteDictionary_shouldReturnBadRequest_whenIdIsBlank() {
        ResponseEntity<?> response = controller.showDeleteDictionary(new MockHttpServletRequest(), "   ");
        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    }
}
