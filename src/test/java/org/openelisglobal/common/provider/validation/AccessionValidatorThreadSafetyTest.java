package org.openelisglobal.common.provider.validation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.openelisglobal.common.util.ConfigurationProperties.Property;
import org.openelisglobal.common.util.DateUtil;
import org.openelisglobal.common.util.DefaultConfigurationProperties;
import org.openelisglobal.internationalization.MessageUtil;
import org.openelisglobal.sample.service.SampleService;
import org.openelisglobal.spring.util.SpringContext;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

public class AccessionValidatorThreadSafetyTest {

    private static final int EXPECTED_MAX_CACHE_SIZE = 10_000;

    private Object previousFactory;
    private Object previousMessages;
    private SampleService sampleService;

    @Before
    public void setUp() {
        previousFactory = ReflectionTestUtils.getField(SpringContext.class, "factory");
        previousMessages = ReflectionTestUtils.getField(MessageUtil.class, "instance");

        sampleService = mock(SampleService.class);
        DefaultConfigurationProperties properties = mock(DefaultConfigurationProperties.class);
        when(properties.getPropertyValue(Property.DEFAULT_DATE_LOCALE)).thenReturn("en-US");

        AutowireCapableBeanFactory factory = mock(AutowireCapableBeanFactory.class);
        when(factory.getBean(SampleService.class)).thenReturn(sampleService);
        when(factory.getBean(DefaultConfigurationProperties.class)).thenReturn(properties);
        ReflectionTestUtils.setField(SpringContext.class, "factory", factory);

        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("format.date.formatKey", Locale.US, "MM/dd/yyyy");
        messages.addMessage("timestamp.format.formatKey", Locale.US, "dd/MM/yyyy HH:mm:ss");
        MessageUtil.setMessageSource(messages);

        clearRequestedNumbers(YearNumAccessionValidator.class);
        clearRequestedNumbers(DigitAccessionValidator.class);
    }

    @After
    public void tearDown() {
        clearRequestedNumbers(YearNumAccessionValidator.class);
        clearRequestedNumbers(DigitAccessionValidator.class);
        ReflectionTestUtils.setField(SpringContext.class, "factory", previousFactory);
        ReflectionTestUtils.setField(MessageUtil.class, "instance", previousMessages);
    }

    @SuppressWarnings("unchecked")
    private static void clearRequestedNumbers(Class<?> clazz) {
        Set<String> set = (Set<String>) ReflectionTestUtils.getField(clazz, "REQUESTED_NUMBERS");
        if (set != null) {
            set.clear();
        }
    }

    @Test
    public void yearNumValidator_respectsReserveFlagAndEmptyDb() {
        String year = DateUtil.getTwoDigitYear();
        when(sampleService.getLargestAccessionNumberWithPrefix(any())).thenReturn(null);

        YearNumAccessionValidator validator = new YearNumAccessionValidator(6, null);

        assertEquals(year + "000001", validator.getNextAvailableAccessionNumber(null, false));
        assertEquals(year + "000001", validator.getNextAvailableAccessionNumber(null, false));
        assertEquals(year + "000001", validator.getNextAvailableAccessionNumber(null, true));
        assertEquals(year + "000002", validator.getNextAvailableAccessionNumber(null, false));
        assertEquals(year + "000002", validator.getNextAvailableAccessionNumber(null, true));
    }

    @Test
    public void digitValidator_respectsReserveFlagAndEmptyDb() {
        when(sampleService.getLargestAccessionNumber()).thenReturn(null);

        DigitAccessionValidator validator = new DigitAccessionValidator(7);

        assertEquals("0000001", validator.getNextAvailableAccessionNumber(null, false));
        assertEquals("0000001", validator.getNextAvailableAccessionNumber(null, false));
        assertEquals("0000001", validator.getNextAvailableAccessionNumber(null, true));
        assertEquals("0000002", validator.getNextAvailableAccessionNumber(null, false));
        assertEquals("0000002", validator.getNextAvailableAccessionNumber(null, true));
    }

    @Test
    public void yearNumValidator_concurrentReservationsAreUnique() throws Exception {
        String year = DateUtil.getTwoDigitYear();
        when(sampleService.getLargestAccessionNumberWithPrefix(any())).thenReturn(year + "000001");

        YearNumAccessionValidator validator = new YearNumAccessionValidator(6, null);
        Set<String> results = runConcurrentReservations(validator, 16, 50);

        assertEquals(16 * 50, results.size());
    }

    @Test
    public void digitValidator_concurrentReservationsAreUnique() throws Exception {
        when(sampleService.getLargestAccessionNumber()).thenReturn("0000001");

        DigitAccessionValidator validator = new DigitAccessionValidator(7);
        Set<String> results = runConcurrentReservations(validator, 16, 50);

        assertEquals(16 * 50, results.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void yearNumValidator_boundsRequestedNumbersCacheAndEvictsOldest() {
        String year = DateUtil.getTwoDigitYear();
        AtomicInteger counter = new AtomicInteger(0);
        when(sampleService.getLargestAccessionNumberWithPrefix(any()))
                .thenAnswer(inv -> year + String.format("%06d", counter.getAndIncrement()));

        YearNumAccessionValidator validator = new YearNumAccessionValidator(6, null);
        int totalReservations = EXPECTED_MAX_CACHE_SIZE + 5;
        for (int i = 0; i < totalReservations; i++) {
            validator.getNextAvailableAccessionNumber(null, true);
        }

        Set<String> reserved = (Set<String>) ReflectionTestUtils.getField(YearNumAccessionValidator.class,
                "REQUESTED_NUMBERS");
        assertEquals(EXPECTED_MAX_CACHE_SIZE, reserved.size());
        assertFalse(reserved.contains(year + "000001"));
        assertFalse(reserved.contains(year + "000005"));
        assertTrue(reserved.contains(year + "000006"));
        assertTrue(reserved.contains(year + String.format("%06d", totalReservations)));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void digitValidator_boundsRequestedNumbersCacheAndEvictsOldest() {
        AtomicInteger counter = new AtomicInteger(0);
        when(sampleService.getLargestAccessionNumber())
                .thenAnswer(inv -> String.format("%07d", counter.getAndIncrement()));

        DigitAccessionValidator validator = new DigitAccessionValidator(7);
        int totalReservations = EXPECTED_MAX_CACHE_SIZE + 5;
        for (int i = 0; i < totalReservations; i++) {
            validator.getNextAvailableAccessionNumber(null, true);
        }

        Set<String> reserved = (Set<String>) ReflectionTestUtils.getField(DigitAccessionValidator.class,
                "REQUESTED_NUMBERS");
        assertEquals(EXPECTED_MAX_CACHE_SIZE, reserved.size());
        assertFalse(reserved.contains("0000001"));
        assertFalse(reserved.contains("0000005"));
        assertTrue(reserved.contains("0000006"));
        assertTrue(reserved.contains(String.format("%07d", totalReservations)));
    }

    @Test
    public void yearNumValidator_doesNotReissueEvictedReservationWhenDbMaxIsStale() {
        String year = DateUtil.getTwoDigitYear();
        AtomicInteger counter = new AtomicInteger(0);
        when(sampleService.getLargestAccessionNumberWithPrefix(any())).thenAnswer(inv -> {
            int n = counter.getAndIncrement();
            // Advance DB max while filling the cache, then keep DB max stale at 000001
            // across eviction
            return year + String.format("%06d", n < EXPECTED_MAX_CACHE_SIZE ? n : 1);
        });

        YearNumAccessionValidator validator = new YearNumAccessionValidator(6, null);
        // Reserve 10,000 entries cleanly (000001 .. 010000), DB max stays at 000001 for
        // calls >= 2
        Set<String> allIssued = new HashSet<>();
        for (int i = 0; i < EXPECTED_MAX_CACHE_SIZE; i++) {
            assertTrue(allIssued.add(validator.getNextAvailableAccessionNumber(null, true)));
        }

        // Next reservations exceed cache capacity while DB max is still stale at
        // 000001;
        // evicted entries (e.g. 000001, 000002) must never be re-issued.
        for (int i = 0; i < 5; i++) {
            String next = validator.getNextAvailableAccessionNumber(null, true);
            assertTrue("Duplicate accession number issued after eviction: " + next, allIssued.add(next));
        }

        // Preview (reserve = false) must also skip evicted numbers when DB max is stale
        String preview = validator.getNextAvailableAccessionNumber(null, false);
        assertFalse("Preview must not return an evicted accession number: " + preview, allIssued.contains(preview));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void digitValidator_concurrentReservationsAcrossEvictionBoundaryHaveNoDuplicates() throws Exception {
        AtomicInteger counter = new AtomicInteger(0);
        when(sampleService.getLargestAccessionNumber()).thenAnswer(inv -> {
            int n = counter.getAndIncrement();
            return String.format("%07d", n < EXPECTED_MAX_CACHE_SIZE - 50 ? n : 0);
        });

        DigitAccessionValidator validator = new DigitAccessionValidator(7);
        Set<String> preExisting = new HashSet<>();
        for (int i = 0; i < EXPECTED_MAX_CACHE_SIZE - 50; i++) {
            assertTrue(preExisting.add(validator.getNextAvailableAccessionNumber(null, true)));
        }

        // Now DB max stays stale at 0009950 while 8 threads concurrently reserve 25
        // numbers each (200 total),
        // pushing total reservations past EXPECTED_MAX_CACHE_SIZE (10,000) and
        // triggering concurrent eviction.
        Set<String> concurrentResults = runConcurrentReservations(validator, 8, 25);

        assertEquals(8 * 25, concurrentResults.size());
        assertTrue("Concurrent reservation re-issued an already-reserved/evicted number",
                Collections.disjoint(concurrentResults, preExisting));

        Set<String> reserved = (Set<String>) ReflectionTestUtils.getField(DigitAccessionValidator.class,
                "REQUESTED_NUMBERS");
        assertEquals(EXPECTED_MAX_CACHE_SIZE, reserved.size());
    }

    private static Set<String> runConcurrentReservations(IAccessionNumberGenerator validator, int threads,
            int perThread) throws Exception {
        Set<String> results = Collections.synchronizedSet(new HashSet<>());
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    for (int i = 0; i < perThread; i++) {
                        results.add(validator.getNextAvailableAccessionNumber(null, true));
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
        return results;
    }
}