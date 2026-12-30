package org.openelisglobal.common.service;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.BaseWebContextSensitiveTest;
import org.openelisglobal.patient.service.PatientIdDocumentService;
import org.openelisglobal.patient.service.PatientPhotoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

public class DatabaseCleanServiceImplTest extends BaseWebContextSensitiveTest {

    @Autowired
    private PatientPhotoService patientPhotoService;

    @Autowired
    private PatientIdDocumentService patientIdDocumentService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @PersistenceContext
    private EntityManager entityManager;

    private DatabaseCleanService databaseCleanService;

    @Before
    public void setUp() throws Exception {
        executeDataSetWithStateManagement("testdata/patient.xml");
        ensureReferenceTables("PATIENT_PHOTO", "PATIENT_ID_DOCUMENT");
        // common.service is outside the test component scan
        databaseCleanService = applicationContext.getAutowireCapableBeanFactory()
                .createBean(DatabaseCleanServiceImpl.class);
    }

    @Test
    public void cleanDatabase_shouldRemovePatientPhotosAndIdDocuments() throws IOException {
        String patientId = "101";
        String image = createImageBase64();

        // Cleaning empties shared tables, so everything here is rolled back
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            patientPhotoService.savePhoto(patientId, image, "1");
            patientIdDocumentService.saveDocument(patientId, image, "NATIONAL_ID", "National ID", "1");
            entityManager.flush();
            assertNotNull(patientPhotoService.getPhotoByPatientId(patientId, false));
            assertFalse(patientIdDocumentService.getDocumentsByPatientId(patientId).isEmpty());

            databaseCleanService.cleanDatabase();
            entityManager.clear();

            assertNull(patientPhotoService.getPhotoByPatientId(patientId, false));
            assertTrue(patientIdDocumentService.getDocumentsByPatientId(patientId).isEmpty());
        });
    }

    private static String createImageBase64() throws IOException {
        BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes.toByteArray());
    }
}
