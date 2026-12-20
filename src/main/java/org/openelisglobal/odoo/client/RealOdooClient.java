package org.openelisglobal.odoo.client;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import lombok.extern.slf4j.Slf4j;
import org.apache.xmlrpc.XmlRpcException;

@Slf4j
public class RealOdooClient implements OdooConnection {

    static final int MAX_ATTEMPTS = 3;

    private static final long BASE_DELAY_MILLIS = 1000;

    private static final long MAX_JITTER_MILLIS = 1000;

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    private final OdooClient odooClient;

    private final boolean available;

    public RealOdooClient(OdooClient odooClient) {
        this(odooClient, Thread::sleep);
    }

    RealOdooClient(OdooClient odooClient, Sleeper sleeper) {
        this.odooClient = odooClient;
        this.available = connectToOdoo(sleeper);
    }

    /**
     * Tries to connect up to {@link #MAX_ATTEMPTS} times, waiting longer after each
     * failure. A random part is added so that several servers starting together
     * don't call Odoo at the same moment. The application start waits for this, so
     * the delays add up to less than 5 seconds.
     */
    private boolean connectToOdoo(Sleeper sleeper) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                odooClient.init();
                log.info("Successfully connected to Odoo at startup.");
                return true;
            } catch (Exception e) {
                if (attempt == MAX_ATTEMPTS || !canRetry(e)) {
                    log.error("Failed to connect to Odoo at startup after {} attempt(s): {}", attempt, e.getMessage(),
                            e);
                    return false;
                }
                long delay = BASE_DELAY_MILLIS * (1L << (attempt - 1))
                        + ThreadLocalRandom.current().nextLong(MAX_JITTER_MILLIS);
                log.warn("Odoo connection attempt {}/{} failed: {}. Trying again in {} ms.", attempt, MAX_ATTEMPTS,
                        e.getMessage(), delay);
                try {
                    sleeper.sleep(delay);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    log.warn("Interrupted while waiting to connect to Odoo.");
                    return false;
                }
            }
        }
        return false;
    }

    /**
     * Only a failed call to the server can work on the next attempt. A missing
     * setting, a malformed URL or rejected credentials fail the same way each time.
     */
    private static boolean canRetry(Exception e) {
        return e.getCause() instanceof XmlRpcException;
    }

    @Override
    public boolean isAvailable() {
        return available;
    }

    @Override
    public Integer create(String model, List<Map<String, Object>> dataParams) {
        if (!available)
            throw new IllegalStateException("Odoo is not available");
        return odooClient.create(model, dataParams);
    }

    @Override
    public Object[] searchAndRead(String model, List<Object> criteria, List<String> fields) {
        if (!available)
            throw new IllegalStateException("Odoo is not available");
        return odooClient.searchAndRead(model, criteria, fields);
    }
}
