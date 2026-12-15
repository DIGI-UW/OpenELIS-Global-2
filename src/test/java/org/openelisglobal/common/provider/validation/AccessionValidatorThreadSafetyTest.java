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
    public void boundedReservationSet_evictsOldestFifoAndTracksMonotonicFloor() {
        Set<String> bounded = AccessionNumberReservationCache.newBoundedSet(3);
        assertTrue(bounded.add("001"));
        assertTrue(bounded.add("002"));
        assertTrue(bounded.add("003"));
        assertFalse(bounded.add("001")); // duplicate is rejected without changing FIFO order
        assertTrue(bounded.contains("001")); // read path must not mutate eviction order
        assertTrue(bounded.add("004")); // evicts 001 (oldest FIFO) and sets floor to 001

        assertEquals(3, bounded.size());
        // Evicted numbers at or below the floor still read as reserved so they are not
        // re-issued
        assertTrue(bounded.contains("001"));
        assertFalse(bounded.add("001"));
        assertTrue(bounded.contains("002"));
        assertTrue(bounded.contains("003"));
        assertTrue(bounded.contains("004"));

        // Re-adding 002 fails without refreshing it; next insert evicts 002 (still
        // keeping 003, 004)
        assertFalse(bounded.add("002"));
        assertTrue(bounded.add("005"));
        assertEquals(3, bounded.size());
        assertFalse(bounded.add("002"));
        assertTrue(bounded.contains("003"));
        assertTrue(bounded.contains("004"));
        assertTrue(bounded.contains("005"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void yearNumValidator_fixedDbDoesNotReissueEvictedNumbers() {
        String year = DateUtil.getTwoDigitYear();
        when(sampleService.getLargestAccessionNumberWithPrefix(any())).thenReturn(year + "000001");
        int total = AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS + 2;
        YearNumAccessionValidator validator = new YearNumAccessionValidator(6, null);

        Set<String> issued = new HashSet<>(total);
        for (int i = 0; i < total; i++) {
            String next = validator.getNextAvailableAccessionNumber(null, true);
            assertTrue("Duplicate accession number issued after eviction: " + next, issued.add(next));
        }
        assertEquals(total, issued.size());

        Set<String> requested = (Set<String>) ReflectionTestUtils.getField(YearNumAccessionValidator.class,
                "REQUESTED_NUMBERS");
        assertEquals(AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS, requested.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void digitValidator_fixedDbDoesNotReissueEvictedNumbers() {
        when(sampleService.getLargestAccessionNumber()).thenReturn("0000001");
        int total = AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS + 2;
        DigitAccessionValidator validator = new DigitAccessionValidator(7);

        Set<String> issued = new HashSet<>(total);
        for (int i = 0; i < total; i++) {
            String next = validator.getNextAvailableAccessionNumber(null, true);
            assertTrue("Duplicate accession number issued after eviction: " + next, issued.add(next));
        }
        assertEquals(total, issued.size());

        Set<String> requested = (Set<String>) ReflectionTestUtils.getField(DigitAccessionValidator.class,
                "REQUESTED_NUMBERS");
        assertEquals(AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS, requested.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void yearNumValidator_requestedNumbersCacheRemainsBounded() {
        String year = DateUtil.getTwoDigitYear();
        int total = AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS + 50;
        YearNumAccessionValidator validator = new YearNumAccessionValidator(6, null);

        for (int i = 1; i <= total; i++) {
            String prev = String.format("%s%06d", year, i);
            when(sampleService.getLargestAccessionNumberWithPrefix(any())).thenReturn(prev);
            validator.getNextAvailableAccessionNumber(null, true);
        }

        Set<String> requested = (Set<String>) ReflectionTestUtils.getField(YearNumAccessionValidator.class,
                "REQUESTED_NUMBERS");
        assertEquals(AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS, requested.size());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void digitValidator_requestedNumbersCacheRemainsBounded() {
        int total = AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS + 50;
        DigitAccessionValidator validator = new DigitAccessionValidator(7);

        for (int i = 1; i <= total; i++) {
            String prev = String.format("%07d", i);
            when(sampleService.getLargestAccessionNumber()).thenReturn(prev);
            validator.getNextAvailableAccessionNumber(null, true);
        }

        Set<String> requested = (Set<String>) ReflectionTestUtils.getField(DigitAccessionValidator.class,
                "REQUESTED_NUMBERS");
        assertEquals(AccessionNumberReservationCache.MAX_REQUESTED_NUMBERS, requested.size());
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