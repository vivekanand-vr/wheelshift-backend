package com.wheelshiftpro.config;

import com.wheelshiftpro.service.CacheInvalidationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.annotation.AfterReturning;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Clears the five dashboard caches after any business write, so dashboards never show data older than the
 * last change (they are otherwise cached for 5 minutes).
 *
 * <p>Matches successful, public write-style methods ({@code create*, update*, delete*, move*, assign*, cancel*,
 * convert*, expire*, mark*, increment*}) of the {@code *ServiceImpl} beans. The advice runs <b>outside</b> the
 * transactional proxy (higher precedence than the transaction advisor), i.e. after the commit, so a concurrent
 * dashboard read cannot re-cache pre-commit data.
 *
 * <p>Failures to clear the cache are logged and never fail the business operation; the 5-minute TTL is the fallback.
 */
@Aspect
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 10)
@RequiredArgsConstructor
@Slf4j
public class DashboardCacheEvictionAspect {

    private final CacheInvalidationService cacheInvalidationService;

    @Pointcut("execution(public * com.wheelshiftpro.service.impl.*ServiceImpl.*(..))"
            + " || execution(public * com.wheelshiftpro.service.impl.notifications.*ServiceImpl.*(..))"
            // scope, role and ACL changes alter what an employee's cached dashboard may show
            + " || execution(public * com.wheelshiftpro.service.impl.rbac.*ServiceImpl.*(..))")
    void businessServices() {
    }

    @Pointcut("execution(* *.create*(..)) || execution(* *.update*(..)) || execution(* *.delete*(..))"
            + " || execution(* *.move*(..)) || execution(* *.assign*(..)) || execution(* *.cancel*(..))"
            + " || execution(* *.convert*(..)) || execution(* *.expire*(..)) || execution(* *.mark*(..))"
            + " || execution(* *.increment*(..)) || execution(* *.add*(..)) || execution(* *.remove*(..))")
    void writeMethods() {
    }

    @AfterReturning("businessServices() && writeMethods()")
    public void evictDashboards() {
        try {
            cacheInvalidationService.invalidateDashboards();
        } catch (RuntimeException e) {
            log.warn("Could not clear dashboard caches after a write; entries expire by TTL: {}", e.getMessage());
        }
    }
}
