package org.openelisglobal.common.rest.util;

import static org.junit.Assert.assertEquals;

import java.util.List;
import org.junit.Test;
import org.openelisglobal.common.paging.PagingProperties;
import org.openelisglobal.common.rest.provider.form.DisplayListPagingForm;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

public class DisplayListPagingTest {

    @Test
    public void itemAfterFullPageStartsNextPage() throws Exception {
        Object originalContext = ReflectionTestUtils.getField(SpringContext.class, "context");
        Object originalFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");

        try (GenericApplicationContext context = new GenericApplicationContext()) {
            PagingProperties properties = new PagingProperties();
            properties.setDisplayListPageSize(2);
            context.getBeanFactory().registerSingleton("pagingProperties", properties);
            context.refresh();
            new SpringContext().setApplicationContext(context);

            MockHttpServletRequest request = new MockHttpServletRequest();
            DisplayListPagingForm form = new DisplayListPagingForm();
            DisplayListPaging paging = new DisplayListPaging();
            IdValuePair a = new IdValuePair("A", "First");
            IdValuePair b = new IdValuePair("B", "Second");
            IdValuePair c = new IdValuePair("C", "Third");

            paging.setDatabaseResults(request, form, List.of(a, b, c));
            assertEquals(List.of(a, b), form.getDisplayItems());
            assertEquals("2", form.getPaging().getTotalPages());

            paging.page(request, form, 2);
            assertEquals(List.of(c), form.getDisplayItems());
        } finally {
            ReflectionTestUtils.setField(SpringContext.class, "context", originalContext);
            ReflectionTestUtils.setField(SpringContext.class, "factory", originalFactory);
        }
    }
}
