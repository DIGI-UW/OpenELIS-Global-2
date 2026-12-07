package org.openelisglobal.systemuser.service;

import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.common.constants.Constants;
import org.openelisglobal.common.util.IdValuePair;
import org.openelisglobal.role.service.RoleService;
import org.openelisglobal.role.valueholder.Role;
import org.openelisglobal.test.service.TestSectionService;
import org.openelisglobal.test.service.TestService;
import org.openelisglobal.test.valueholder.TestSection;
import org.openelisglobal.typeofsample.service.TypeOfSampleService;
import org.openelisglobal.typeofsample.valueholder.TypeOfSample;

/**
 * The TB page asks for the sample types of the user's reception lab units. A
 * test that has no sample type must not stop the page from loading.
 */
@RunWith(MockitoJUnitRunner.class)
public class UserServiceSampleTypesForSectionTest {

    private static final String USER = "1";
    private static final String ROLE_ID = "5";

    @Mock
    private RoleService roleService;

    @Mock
    private TestSectionService testSectionService;

    @Mock
    private TestService testService;

    @Mock
    private TypeOfSampleService typeOfSampleService;

    @Spy
    @InjectMocks
    private UserServiceImpl userService;

    @Test
    public void getUserSampleTypes_forASection_skipsATestWithNoSampleType() {
        Role role = new Role();
        role.setId(ROLE_ID);
        when(roleService.getRoleByName(Constants.ROLE_RECEPTION)).thenReturn(role);
        doReturn(List.of(new IdValuePair("200", "TB"))).when(userService).getUserTestSections(USER, ROLE_ID);
        TestSection tb = new TestSection();
        tb.setId("200");
        when(testSectionService.getTestSectionByName("TB")).thenReturn(tb);
        when(testService.getTestsByTestSectionIds(anyList())).thenReturn(List.of(test("11"), test("12")));
        TypeOfSample sputum = new TypeOfSample();
        sputum.setId("100");
        when(typeOfSampleService.getTypeOfSampleForTest("11")).thenReturn(null);
        when(typeOfSampleService.getTypeOfSampleForTest("12")).thenReturn(List.of(sputum));
        when(typeOfSampleService.get("100")).thenReturn(sputum);

        List<IdValuePair> sampleTypes = userService.getUserSampleTypes(USER, Constants.ROLE_RECEPTION, "TB");

        assertEquals(List.of("100"), sampleTypes.stream().map(IdValuePair::getId).toList());
    }

    private static org.openelisglobal.test.valueholder.Test test(String id) {
        org.openelisglobal.test.valueholder.Test test = new org.openelisglobal.test.valueholder.Test();
        test.setId(id);
        return test;
    }
}
