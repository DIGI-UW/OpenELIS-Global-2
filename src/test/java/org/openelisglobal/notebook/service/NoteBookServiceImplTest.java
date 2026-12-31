package org.openelisglobal.notebook.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.notebook.dao.NoteBookDAO;
import org.openelisglobal.notebook.form.NoteBookForm;
import org.openelisglobal.notebook.valueholder.NoteBook;
import org.openelisglobal.systemuser.service.SystemUserService;
import org.openelisglobal.systemuser.valueholder.SystemUser;

@RunWith(MockitoJUnitRunner.class)
public class NoteBookServiceImplTest {

    @Mock
    private NoteBookDAO baseObjectDAO;

    @Mock
    private SystemUserService systemUserService;

    @Spy
    @InjectMocks
    private NoteBookServiceImpl noteBookService;

    @Test
    public void createWithFormValues_setsCreatorFromSystemUserId() {
        SystemUser alice = user("1", "Alice");
        when(systemUserService.get("1")).thenReturn(alice);
        doAnswer(inv -> inv.getArgument(0)).when(noteBookService).save(any(NoteBook.class));

        NoteBookForm form = new NoteBookForm();
        form.setTitle("PCR Protocol");
        form.setIsTemplate(true);
        form.setSystemUserId(1);

        NoteBook created = noteBookService.createWithFormValues(form);

        assertSame(alice, created.getCreator());
        assertEquals("1", created.getSysUserId());
    }

    @Test
    public void updateWithFormValues_preservesOriginalCreatorAndAllowsClearingTags() {
        SystemUser alice = user("1", "Alice");
        NoteBook existing = new NoteBook();
        existing.setId(42);
        existing.setTitle("PCR Run 1");
        existing.setIsTemplate(false);
        existing.setCreator(alice);
        existing.setTags(new ArrayList<>(List.of("urgent", "pcr")));

        when(baseObjectDAO.get(42)).thenReturn(Optional.of(existing));
        doReturn(existing).when(noteBookService).update(any(NoteBook.class));

        NoteBookForm form = new NoteBookForm();
        form.setTitle("PCR Run 1 - Updated");
        form.setIsTemplate(false);
        form.setSystemUserId(2);
        form.setTags(Collections.emptyList());

        noteBookService.updateWithFormValues(42, form);

        assertSame(alice, existing.getCreator());
        assertEquals("2", existing.getSysUserId());
        assertTrue(existing.getTags().isEmpty());
    }

    @Test
    public void updateWithFormValues_nullTagsPreservesExistingTags() {
        NoteBook existing = new NoteBook();
        existing.setId(43);
        existing.setIsTemplate(false);
        existing.setTags(new ArrayList<>(List.of("keep-me")));

        when(baseObjectDAO.get(43)).thenReturn(Optional.of(existing));
        doReturn(existing).when(noteBookService).update(any(NoteBook.class));

        NoteBookForm form = new NoteBookForm();
        form.setTitle("Partial update");
        form.setIsTemplate(false);
        form.setTags(null);

        noteBookService.updateWithFormValues(43, form);

        assertEquals(List.of("keep-me"), existing.getTags());
    }

    private static SystemUser user(String id, String firstName) {
        SystemUser u = new SystemUser();
        u.setId(id);
        u.setFirstName(firstName);
        return u;
    }
}