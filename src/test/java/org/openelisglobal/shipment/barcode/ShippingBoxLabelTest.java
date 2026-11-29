package org.openelisglobal.shipment.barcode;

import java.sql.Date;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for ShippingBoxLabel class
 */
class ShippingBoxLabelTest {
    private static final String TEST_BOX_ID = "TEST-123";
    private static final String TEST_DESTINATION = "Test Facility";
    private static final String TEST_TEMP = "REFRIGERATED";
    private static final int TEST_SAMPLE_COUNT = 5;
    
    @Test
    void testCreationDateWithNormalDate() {
        Date createdDate = new Date(System.currentTimeMillis());
        ShippingBoxLabel label = new ShippingBoxLabel(TEST_BOX_ID, TEST_DESTINATION, TEST_TEMP, TEST_SAMPLE_COUNT, createdDate);
        
        // Verify that the label was created successfully
        assertTrue(label.getAboveFields().size() > 0);
        assertTrue(label.getBelowFields().size() > 0);
    }
    
    @Test
    void testCreationDateWithNullDate() {
        ShippingBoxLabel label = new ShippingBoxLabel(TEST_BOX_ID, TEST_DESTINATION, TEST_TEMP, TEST_SAMPLE_COUNT, null);
        
        // Verify that the label was created successfully with empty date string
        assertTrue(label.getAboveFields().size() > 0);
        assertTrue(label.getBelowFields().size() > 0);
        
        // Check that the date field is empty
        assertEquals("", label.getBelowFields().get(3).getValue());
    }
    
    @Test
    void testCreationDateWithTimestamp() {
        Timestamp timestamp = new Timestamp(System.currentTimeMillis());
        ShippingBoxLabel label = new ShippingBoxLabel(TEST_BOX_ID, TEST_DESTINATION, TEST_TEMP, TEST_SAMPLE_COUNT, timestamp);
        
        // Verify that the label was created successfully
        assertTrue(label.getAboveFields().size() > 0);
        assertTrue(label.getBelowFields().size() > 0);
        
        // Check that the date is formatted correctly
        String expectedDate = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(timestamp);
        assertEquals(expectedDate, label.getBelowFields().get(3).getValue());
    }
    
    @Test
    void testCreationDateWithSqlDate() {
        Date sqlDate = new Date(System.currentTimeMillis());
        ShippingBoxLabel label = new ShippingBoxLabel(TEST_BOX_ID, TEST_DESTINATION, TEST_TEMP, TEST_SAMPLE_COUNT, sqlDate);
        
        // Verify that the label was created successfully
        assertTrue(label.getAboveFields().size() > 0);
        assertTrue(label.getBelowFields().size() > 0);
        
        // Check that the date is formatted correctly
        String expectedDate = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(sqlDate);
        assertEquals(expectedDate, label.getBelowFields().get(3).getValue());
    }
    
    @Test
    void testConcurrentDateFormatting() throws InterruptedException {
        int threadCount = 100;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        
        // Create a shared date to test concurrent access
        Date sharedDate = new Date(System.currentTimeMillis());
        
        for (int i = 0; i < threadCount; i++) {
            executor.execute(() -> {
                try {
                    // Create multiple labels concurrently with the same date
                    ShippingBoxLabel label = new ShippingBoxLabel(TEST_BOX_ID, TEST_DESTINATION, TEST_TEMP, TEST_SAMPLE_COUNT, sharedDate);
                    
                    // Verify that the date is formatted correctly
                    String expectedDate = new SimpleDateFormat("yyyy-MM-dd HH:mm").format(sharedDate);
                    assertEquals(expectedDate, label.getBelowFields().get(3).getValue());
                } finally {
                    latch.countDown();
                }
            });
        }
        
        latch.await(10, TimeUnit.SECONDS);
        executor.shutdown();
        
        assertTrue(executor.awaitTermination(1, TimeUnit.SECONDS));
    }
}