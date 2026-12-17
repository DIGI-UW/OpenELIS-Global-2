package org.openelisglobal.shipment.barcode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.Test;

public class ShippingBoxLabelTest {

    private static Date at(int hour, int minute) {
        return Date.from(LocalDateTime.of(2026, 1, 15, hour, minute, 42).atZone(ZoneId.systemDefault()).toInstant());
    }

    @Test
    public void formatDate_handlesNull() {
        assertEquals("", ShippingBoxLabel.formatDate(null));
    }

    @Test
    public void formatDate_usesTwentyFourHourClockAndDropsSeconds() {
        assertEquals("2026-01-15 00:00", ShippingBoxLabel.formatDate(at(0, 0)));
        assertEquals("2026-01-15 12:34", ShippingBoxLabel.formatDate(at(12, 34)));
        assertEquals("2026-01-15 23:59", ShippingBoxLabel.formatDate(at(23, 59)));
    }

    @Test
    public void formatDate_acceptsTimestampAndSqlDate() {
        Timestamp ts = Timestamp.valueOf(LocalDateTime.of(2026, 1, 15, 14, 5, 9));
        assertEquals("2026-01-15 14:05", ShippingBoxLabel.formatDate(ts));

        java.sql.Date sqlDate = new java.sql.Date(at(10, 20).getTime());
        assertEquals("2026-01-15 10:20", ShippingBoxLabel.formatDate(sqlDate));
    }

    @Test
    public void formatDate_isThreadSafe() throws Exception {
        int threads = 8;
        int iterations = 2_000;
        int distinctDates = 50;

        Date[] dates = new Date[distinctDates];
        String[] expected = new String[distinctDates];
        for (int i = 0; i < distinctDates; i++) {
            dates[i] = Date.from(LocalDateTime.of(2026, 1, 15, 0, 0).plusMinutes(i * 437L)
                    .atZone(ZoneId.systemDefault()).toInstant());
            expected[i] = ShippingBoxLabel.formatDate(dates[i]);
        }

        Queue<String> failures = new ConcurrentLinkedQueue<>();
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int offset = t * 7;
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < iterations; i++) {
                        int k = (offset + i) % distinctDates;
                        String actual = ShippingBoxLabel.formatDate(dates[k]);
                        if (!expected[k].equals(actual)) {
                            failures.add("expected " + expected[k] + " got " + actual);
                        }
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : futures) {
                f.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertTrue("Concurrent formatting mismatch: " + failures.peek(), failures.isEmpty());
    }
}