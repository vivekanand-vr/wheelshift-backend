# Redis Implementation Summary

**Project:** WheelShift Pro  
**Date:** January 2026 (updated December 2026)  
**Status:** ✅ Infrastructure complete · ⚠️ Only dashboards are cached · ✅ Dashboards evicted after writes (aspect) · ⏳ Other regions not wired

---

## Current State at a Glance

| Item | Status |
|------|--------|
| `RedisConfig` cache manager, 26 regions with TTLs | ✅ Implemented |
| `@Cacheable` on the 5 role dashboards (`DashboardServiceImpl`) | ✅ Implemented |
| `@Cacheable`/`@CacheEvict`/`@CachePut`/`@Caching` on any other service | ⏳ Not yet wired (regions configured, unused) |
| Dashboard invalidation on writes (`DashboardCacheEvictionAspect` → `invalidateDashboards()`) | ✅ Implemented — after any successful `create*`/`update*`/`delete*`/`move*`/`assign*`/`cancel*`/`convert*`/`expire*`/`mark*`/`increment*`/`add*`/`remove*` service method (business, notification and `service.impl.rbac` services, so scope/role/ACL changes also clear dashboards), post-commit; 5-min TTL is only the fallback |
| Other `CacheInvalidationService` helpers called from write paths | ⏳ Not wired — only `RoleServiceImpl` calls `evictCache("employeePermissions", id)` |
| `GET /dashboard/me` served from cache | ✅ Yes — it calls the cached methods through the Spring proxy (`@Lazy` self), sharing the role endpoints' cache |
| SSE tickets in Redis (`sse:ticket:*`, 60 s, GETDEL) | ✅ Implemented |
| Redis Pub/Sub fan-out for SSE (`notification:*:*`) | ✅ Implemented |
| ShedLock distributed scheduler locks (Redis provider) | ✅ Implemented |
| Signed file URLs safe inside cached responses (≥ 2 h validity, hourly buckets) | ✅ Implemented |

![Cache-aside read path and write invalidation](../images/caching-flow.png)

---

## What Was Implemented

### 1. Redis Configuration (`RedisConfig.java`)

**Location:** `src/main/java/com/wheelshiftpro/config/RedisConfig.java`

**Features:**
- ✅ Spring Cache integration with `@EnableCaching`
- ✅ Custom cache manager with 26 named cache regions (default TTL 30 min for any other name)
- ✅ Configurable TTL per cache region (5 min - 2 hours)
- ✅ JSON serialization with Jackson (supports Java 8 time types)
- ✅ RedisTemplate for manual cache operations
- ✅ `StringRedisTemplate` + `RedisMessageListenerContainer` (pattern `notification:*:*`) for notification Pub/Sub
- ✅ Null value handling (disabled)

**Cache Regions Configured** (only the dashboard regions are populated today; the rest are ⏳ configured but unused):
- **Dashboards:** 5 cache regions (5 min TTL each)
- **Inventory:** Cars, car details, car models, car statistics
- **Business:** Clients, employees, sales, transactions
- **Operations:** Inquiries, reservations, tasks, events
- **RBAC:** Roles, permissions (2 hour TTL)
- **Notifications:** Notifications and templates
- **Storage / inspections:** Storage locations, location capacity, inspections

### 2. Dashboard Caching Implementation

**Location:** `src/main/java/com/wheelshiftpro/service/impl/DashboardServiceImpl.java`

**Changes:**
- Added `@Cacheable` annotations to all dashboard methods
- Cache keys based on employeeId for personalization
- 5-minute TTL for real-time data freshness

**Methods Cached:**
```java
@Cacheable(value = "adminDashboard", key = "#employeeId")
public AdminDashboardResponse getAdminDashboard(Long employeeId) { ... }

@Cacheable(value = "salesDashboard", key = "#employeeId")
public SalesDashboardResponse getSalesDashboard(Long employeeId) { ... }

@Cacheable(value = "inspectorDashboard", key = "#employeeId")
public InspectorDashboardResponse getInspectorDashboard(Long employeeId) { ... }

@Cacheable(value = "financeDashboard", key = "#employeeId")
public FinanceDashboardResponse getFinanceDashboard(Long employeeId) { ... }

@Cacheable(value = "storeManagerDashboard", key = "#employeeId")
public StoreManagerDashboardResponse getStoreManagerDashboard(Long employeeId) { ... }
```

> `getCurrentUserDashboard` (`GET /dashboard/me`) calls these methods through the Spring proxy (`@Lazy self`), so it uses the same cache as the role endpoints. Dashboard entries are evicted by `config/DashboardCacheEvictionAspect` after any successful write-style method of a `service.impl.*ServiceImpl` / `service.impl.notifications.*ServiceImpl` class (post-commit; cache errors are logged, never fail the write). The 5-minute TTL is only the fallback.

### 3. Cache Invalidation Service

**Location:** `src/main/java/com/wheelshiftpro/service/CacheInvalidationService.java`

**Features:**
- ✅ Centralized cache invalidation management
- ✅ Resource-specific invalidation methods
- ✅ Dashboard invalidation (all or per employee)
- ✅ Async invalidation support
- ✅ Cascade invalidation (e.g., car update → invalidate dashboards)
- ✅ Comprehensive logging
- ⏳ **Only `invalidateDashboards()` is wired** (called by `DashboardCacheEvictionAspect` after writes); the other helpers are not called from write paths. The only other production caller is `RoleServiceImpl` (`evictCache("employeePermissions", employeeId)` when a role's permissions change); that region is not populated by any `@Cacheable`, so the call is currently a no-op.

**Key Methods:**
```java
// Invalidate specific resources
invalidateCarCaches()
invalidateSaleCaches()
invalidateClientCaches()
invalidateEmployeeCaches()
invalidateInquiryCaches()
invalidateReservationCaches()
invalidateFinancialCaches()
invalidateLocationCaches()
invalidateInspectionCaches()
invalidateTaskCaches()
invalidateNotificationCaches()

// Invalidate dashboards
invalidateDashboards()                    // All dashboards
invalidateEmployeeDashboards(employeeId)  // Specific employee

// Global operations
clearCache(cacheName)     // Clear specific cache
clearAllCaches()          // Clear everything
asyncClearAllCaches()     // Async clear
```

### 4. Other Redis Uses (Non-Cache)

| Use | Keys / Channels | Code |
|-----|-----------------|------|
| SSE tickets — single-use, **60 s TTL**, redeemed atomically with **GETDEL**; issued by `POST /notifications/stream-ticket` | `sse:ticket:{ticket}` | `service/impl/notifications/SseTicketServiceImpl.java` |
| Pub/Sub fan-out of notifications to SSE emitters on every instance (Kafka consumer → `convertAndSend` → listener) | `notification:{RECIPIENT_TYPE}:{id}` | `messaging/NotificationKafkaConsumer.java`, `notification/NotificationRedisMessageListener.java` |
| ShedLock distributed locks for the 5 `@SchedulerLock` schedulers | `job-lock:wheelshift:{jobName}` | `config/ShedLockConfig.java` |

### 5. Signed File URLs and Caching

All `*Url` fields in responses are signed (`utils/FileUrlSigner`) with a time-bucketed expiry (`file.url.bucket-seconds=3600`, `file.url.ttl-seconds=7200`): every URL is valid for at least 2 hours and stable within the hour, so cached responses with TTL ≤ 1 hour never contain expired links.

### 6. Documentation

**Created:**
1. ✅ **Redis Caching Guide** (`docs/caching/REDIS_CACHING_GUIDE.md`) - 400+ lines
   - Configuration setup
   - Cache regions and TTLs
   - @Cacheable usage examples
   - Cache invalidation patterns
   - Manual Redis operations
   - Best practices
   - Monitoring and debugging
   - Common patterns
   - Troubleshooting

2. ✅ **Cache Invalidation Reference** (`docs/caching/CACHE_INVALIDATION_REFERENCE.md`) - 350+ lines
   - Quick decision tree
   - Scenario-based examples for all entities
   - Annotation quick reference
   - Service API reference
   - Testing guidelines
   - Best practices checklist

**Updated:**
- ✅ README.md - Added Redis caching to features
- ✅ Product Documentation - Added section 5.4 Redis Caching System
- ✅ Development status - Added Redis Caching as complete

---

## How to Use

### Starting Redis

```bash
# Start Redis with Docker Compose
docker-compose up -d redis

# Verify Redis is running
docker-compose ps redis

# Connect to Redis CLI
docker-compose exec redis redis-cli
redis-cli> ping
PONG
```

### Using Caching in Services

> The options below are the intended patterns for extending caching beyond dashboards; none of them is applied to `CarServiceImpl` (or any non-dashboard service) yet.

#### Option 1: Automatic with @Cacheable

```java
@Service
public class CarServiceImpl implements CarService {
    
    @Cacheable(value = "carDetails", key = "#carId")
    public CarDTO getCarById(Long carId) {
        // First call: queries database and caches result
        // Subsequent calls: returns from cache (no database query)
        return carRepository.findById(carId)
                .map(carMapper::toDTO)
                .orElseThrow();
    }
}
```

#### Option 2: Manual Invalidation

```java
@Service
@RequiredArgsConstructor
public class CarServiceImpl implements CarService {
    
    private final CacheInvalidationService cacheInvalidation;
    
    public CarDTO updateCar(Long carId, CarUpdateDTO dto) {
        // Update database
        Car updated = carRepository.save(car);
        
        // Invalidate caches
        cacheInvalidation.invalidateCarCache(carId);
        cacheInvalidation.invalidateDashboards();
        
        return carMapper.toDTO(updated);
    }
}
```

#### Option 3: Automatic with @CacheEvict

```java
@Service
public class CarServiceImpl implements CarService {
    
    @CacheEvict(value = {"carDetails", "cars", "carStatistics"}, key = "#carId")
    public CarDTO updateCar(Long carId, CarUpdateDTO dto) {
        // Caches automatically invalidated after method execution
        return carRepository.save(car);
    }
}
```

---

## Performance Impact

### Expected Improvements

> Estimates, not measurements. Only the dashboard row applies today; the others assume the ⏳ regions get wired.

| Operation | Before Caching | After Caching | Improvement |
|-----------|----------------|---------------|-------------|
| Dashboard Load | ~2000ms | ~50ms | **97.5% faster** |
| Car Details | ~150ms | ~10ms | **93% faster** |
| Car List (paginated) | ~300ms | ~15ms | **95% faster** |
| Statistics | ~1000ms | ~30ms | **97% faster** |

### Database Load Reduction

- **Expected reduction:** 70-85% fewer queries
- **Peak load handling:** 3-5x more concurrent users
- **Response time:** Sub-100ms for cached operations

---

## Implementation Checklist

### Phase 1: Configuration ✅
- [x] Create RedisConfig.java
- [x] Configure cache regions and TTLs
- [x] Setup JSON serialization
- [x] Configure RedisTemplate

### Phase 2: Service Integration ✅
- [x] Add caching to DashboardService
- [x] Create CacheInvalidationService
- [x] Add logging for cache operations
- [x] Evict dashboards after writes (`DashboardCacheEvictionAspect`)
- [ ] Call the other CacheInvalidationService helpers / `@CacheEvict` from write paths (non-dashboard regions)
- [ ] Wire `@Cacheable` for non-dashboard regions
- [x] Make `GET /dashboard/me` hit the cache (avoid self-invocation)

### Phase 3: Documentation ✅
- [x] Create Redis Caching Guide
- [x] Create Cache Invalidation Reference
- [x] Update README.md
- [x] Update Product Documentation

### Phase 4: Testing 🚧 (Next Steps)
- [ ] Test cache hit/miss rates
- [ ] Test cache invalidation
- [ ] Load testing with Redis
- [ ] Monitor Redis memory usage
- [ ] Verify dashboard performance improvements

### Phase 5: Production Deployment 📋 (Planned)
- [ ] Configure Redis persistence (RDB + AOF)
- [ ] Setup Redis monitoring (RedisInsight)
- [ ] Configure Redis alerts
- [ ] Setup Redis backups
- [ ] Document Redis maintenance procedures

---

## Next Steps (Recommended)

### 1. Add Caching to More Services

**High Priority:**
```java
// CarService
@Cacheable(value = "carDetails", key = "#carId")
public CarDTO getCarById(Long carId) { ... }

@Cacheable(value = "cars", key = "#status + '_' + #page + '_' + #size")
public Page<CarDTO> findByStatus(CarStatus status, int page, int size) { ... }

// SaleService
@Cacheable(value = "sales", key = "#year + '_' + #month")
public List<SaleDTO> getSalesByMonth(int year, int month) { ... }

// ClientService
@Cacheable(value = "clients", key = "#clientId")
public ClientDTO getClientById(Long clientId) { ... }
```

### 2. Add Cache Invalidation to Update Methods

```java
// Example pattern for all update operations
@CacheEvict(value = {"entityCache", "relatedCache"}, key = "#entityId")
public EntityDTO updateEntity(Long entityId, EntityUpdateDTO dto) {
    // Update logic
    cacheInvalidationService.invalidateDashboards();
    return ...;
}
```

### 3. Setup Monitoring

**Install RedisInsight:**
```bash
# Option 1: Docker
docker run -d -p 8001:8001 redislabs/redisinsight:latest

# Access at: http://localhost:8001
```

**Add Cache Statistics Endpoint:**
```java
@RestController
@RequestMapping("/api/v1/admin/cache")
public class CacheAdminController {
    
    @GetMapping("/stats")
    public Map<String, Object> getCacheStatistics() {
        // Return cache hit/miss rates, memory usage, etc.
    }
    
    @PostMapping("/clear")
    public void clearAllCaches() {
        cacheInvalidationService.clearAllCaches();
    }
}
```

### 4. Add Integration Tests

```java
@SpringBootTest
@AutoConfigureTestDatabase
class CacheIntegrationTest {
    
    @Test
    void shouldCacheDashboardData() {
        // First call - cache miss
        var result1 = dashboardService.getAdminDashboard(1L);
        
        // Second call - cache hit (no database query)
        var result2 = dashboardService.getAdminDashboard(1L);
        
        assertThat(result1).isEqualTo(result2);
        // Verify only 1 database query was made
    }
}
```

---

## Troubleshooting

### Problem: Redis connection refused

**Solution:**
```bash
# Check if Redis is running
docker-compose ps redis

# Start Redis
docker-compose up -d redis

# Check Redis logs
docker-compose logs redis
```

### Problem: Cache not working

**Checklist:**
1. Is `@EnableCaching` present in RedisConfig?
2. Is the method public?
3. Is the method being called from outside the class?
4. Are dependencies (spring-boot-starter-data-redis) present?
5. Check application.properties for Redis configuration

### Problem: Serialization errors

**Solution:**
```java
// Ensure DTOs implement Serializable
public class CarDTO implements Serializable {
    private static final long serialVersionUID = 1L;
    // ...
}

// Or use @JsonSerialize/@JsonDeserialize
@JsonSerialize
@JsonDeserialize
public class CarDTO { ... }
```

---

## Redis Configuration Reference

### application.properties

```properties
# Redis Configuration
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}
spring.data.redis.password=${REDIS_PASSWORD:}
spring.cache.type=redis
spring.cache.redis.time-to-live=600000   # ignored: RedisConfig's CacheManager sets 30 min default

# SSE ticket lifetime (seconds)
# notification.sse.ticket-ttl-seconds=60   (default)

# Signed file URLs (must outlive the longest used cache TTL)
file.url.ttl-seconds=${FILE_URL_TTL_SECONDS:7200}
file.url.bucket-seconds=3600
```

Prod (`application-prod.properties`) also sets `spring.data.redis.ssl.enabled=true`; tests use `spring.cache.type=none`.

### docker-compose.yml

```yaml
redis:
  image: redis:7-alpine
  ports:
    - "6379:6379"
  volumes:
    - redis_data:/data
  healthcheck:
    test: ["CMD", "redis-cli", "ping"]
```

`docker-compose-dev.yml` runs `redis-server --appendonly yes`. No `maxmemory` policy is configured; if you add one, prefer `volatile-lru` over `allkeys-lru` so non-cache keys (SSE tickets, ShedLock locks) are not evicted early.

---

## Resources

**Documentation:**
- [Redis Caching Guide](REDIS_CACHING_GUIDE.md)
- [Cache Invalidation Reference](CACHE_INVALIDATION_REFERENCE.md)
- [Spring Cache Documentation](https://docs.spring.io/spring-framework/docs/current/reference/html/integration.html#cache)
- [Redis Official Docs](https://redis.io/docs/)

**Tools:**
- [RedisInsight](https://redis.com/redis-enterprise/redis-insight/) - GUI for Redis
- [Redis CLI](https://redis.io/docs/manual/cli/) - Command-line interface

---

**Implementation Complete:** ✅ (infrastructure + dashboards; other regions ⏳)  
**Documentation Complete:** ✅  
**Ready for Testing:** ✅  
**Ready for Production:** 🚧 (Pending testing and monitoring setup)

---

**Questions or Issues?**
Refer to the [Redis Caching Guide](REDIS_CACHING_GUIDE.md) or [Cache Invalidation Reference](CACHE_INVALIDATION_REFERENCE.md) for detailed information.
