package org.openelisglobal.config;

import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

/**
 * Central Spring cache configuration (Caffeine) for small reference-data
 * lookups (#3715). Entries load lazily on first use, inside the loading
 * method's transaction, and are evicted when the underlying data is written.
 *
 * <p>
 * The cache advice is ordered just ahead of the transaction advice so a cache
 * hit does not open a transaction, while advice with a higher precedence (such
 * as method security) still runs first.
 */
@Configuration
@EnableCaching(proxyTargetClass = true, order = Ordered.LOWEST_PRECEDENCE - 1)
public class CacheConfig {

    public static final String STATUSES = "statuses";

    @Bean
    public CacheManager cacheManager() {
        // Fixed cache names: a typo in a cache name fails instead of making a
        // new cache.
        return new CaffeineCacheManager(STATUSES);
    }
}
