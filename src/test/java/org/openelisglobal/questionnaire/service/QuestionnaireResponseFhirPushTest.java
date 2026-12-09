package org.openelisglobal.questionnaire.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.hl7.fhir.r4.model.QuestionnaireResponse;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import org.openelisglobal.dataexchange.fhir.FhirConfig;
import org.openelisglobal.dataexchange.fhir.service.FhirPersistanceService;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * OGC-1239: Modify Order stores changed program answers locally inside its
 * transaction and sends them to the FHIR store, which reads prefer, only once
 * that transaction commits.
 */
@RunWith(MockitoJUnitRunner.class)
public class QuestionnaireResponseFhirPushTest {

    @Mock
    private FhirConfig fhirConfig;

    @Mock
    private FhirPersistanceService fhirPersistanceService;

    @InjectMocks
    private QuestionnaireStorageServiceImpl storage;

    private QuestionnaireResponse answers;

    @Before
    public void setUp() {
        answers = new QuestionnaireResponse();
        answers.setId("7bdab396-b179-4a1e-a57b-97f314ef11b7");
    }

    @After
    public void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    public void insideATransaction_sendsTheAnswersOnlyOnceItCommits() throws Exception {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("https://fhir.openelis.org:8443/fhir/");
        TransactionSynchronizationManager.initSynchronization();

        storage.sendQuestionnaireResponseToFhirStoreAfterCommit(answers);

        verify(fhirPersistanceService, never()).updateFhirResourceInFhirStore(any());
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCommit();
        }
        verify(fhirPersistanceService).updateFhirResourceInFhirStore(answers);
    }

    @Test
    public void insideATransactionThatRollsBack_neverSendsTheAnswers() throws Exception {
        lenient().when(fhirConfig.getLocalFhirStorePath()).thenReturn("https://fhir.openelis.org:8443/fhir/");
        TransactionSynchronizationManager.initSynchronization();

        storage.sendQuestionnaireResponseToFhirStoreAfterCommit(answers);
        for (TransactionSynchronization synchronization : TransactionSynchronizationManager.getSynchronizations()) {
            synchronization.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
        }

        verify(fhirPersistanceService, never()).updateFhirResourceInFhirStore(any());
    }

    @Test
    public void outsideATransaction_sendsTheAnswersAtOnce() throws Exception {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("https://fhir.openelis.org:8443/fhir/");

        storage.sendQuestionnaireResponseToFhirStoreAfterCommit(answers);

        verify(fhirPersistanceService).updateFhirResourceInFhirStore(answers);
    }

    @Test
    public void withoutAFhirStore_sendsNothing() throws Exception {
        when(fhirConfig.getLocalFhirStorePath()).thenReturn("");

        storage.sendQuestionnaireResponseToFhirStoreAfterCommit(answers);

        verify(fhirPersistanceService, never()).updateFhirResourceInFhirStore(any());
    }
}
