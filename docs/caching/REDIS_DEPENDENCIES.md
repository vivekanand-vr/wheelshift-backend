# Redis Dependencies - Add to pom.xml

> **Status (December 2026):** These dependencies are already in the project's `pom.xml` (Spring Boot **4.0.3**, Java 17). This page is kept as a reference. What the project actually declares for Redis:
>
> | Artifact | Purpose |
> |----------|---------|
> | `spring-boot-starter-data-redis` | Lettuce client, `RedisTemplate`/`StringRedisTemplate`, Pub/Sub listener container |
> | `spring-boot-starter-cache` | Spring cache abstraction (`@EnableCaching`, `RedisCacheManager`) |
> | `net.javacrumbs.shedlock:shedlock-spring` + `shedlock-provider-redis-spring` (`${shedlock.version}` = 5.13.0) | Redis-backed distributed locks for `@Scheduled` jobs (`config/ShedLockConfig.java`) |
>
> No explicit `lettuce-core`, `jedis` or Jackson artifacts are declared; Lettuce and the Jackson 2 modules used by `RedisConfig`'s `GenericJackson2JsonRedisSerializer` come in transitively. No connection-pool properties are configured.
>
> Besides caching, Redis also backs SSE tickets (`sse:ticket:*`), notification Pub/Sub fan-out (`notification:*:*`) and ShedLock - see [REDIS_CACHING_GUIDE.md](REDIS_CACHING_GUIDE.md#other-redis-uses-non-cache).

Add these dependencies to your `pom.xml` file if not already present:

```xml
<!-- Redis and Caching Dependencies -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-data-redis</artifactId>
</dependency>

<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-cache</artifactId>
</dependency>

<!-- Redis Connection Pool (Lettuce - default) -->
<dependency>
    <groupId>io.lettuce</groupId>
    <artifactId>lettuce-core</artifactId>
</dependency>

<!-- OR use Jedis instead of Lettuce (uncomment if preferred) -->
<!--
<dependency>
    <groupId>redis.clients</groupId>
    <artifactId>jedis</artifactId>
</dependency>
-->

<!-- Jackson for JSON serialization (usually already present) -->
<dependency>
    <groupId>com.fasterxml.jackson.core</groupId>
    <artifactId>jackson-databind</artifactId>
</dependency>

<dependency>
    <groupId>com.fasterxml.jackson.datatype</groupId>
    <artifactId>jackson-datatype-jsr310</artifactId>
</dependency>
```

## Verification

After adding dependencies, run:

```bash
./mvnw clean install
```

Check that there are no dependency conflicts in the build output.

## application.properties

The project uses the Spring Boot 3+/4 `spring.data.redis.*` namespace (the old `spring.redis.*` keys are no longer read). Actual configuration in `application.properties`:

```properties
# Redis Configuration
spring.data.redis.host=${REDIS_HOST:localhost}
spring.data.redis.port=${REDIS_PORT:6379}
spring.data.redis.password=${REDIS_PASSWORD:}
spring.cache.type=redis
spring.cache.redis.time-to-live=600000
```

Production (`application-prod.properties`) requires `REDIS_HOST` and `REDIS_PASSWORD` and sets `spring.data.redis.ssl.enabled=true`. The test profile sets `spring.cache.type=none`.

Cache names and TTLs are **not** set via `spring.cache.cache-names`; they are defined in code in `config/RedisConfig.java` (26 regions, 30-minute default, nulls not cached), which also overrides `spring.cache.redis.time-to-live`.

Optional pool/timeout tuning (not currently set; Lettuce pooling additionally requires `org.apache.commons:commons-pool2`):

```properties
# spring.data.redis.timeout=2000ms
# spring.data.redis.lettuce.pool.max-active=8
# spring.data.redis.lettuce.pool.max-idle=8
# spring.data.redis.lettuce.pool.min-idle=0
```

## Testing Redis Connection

Create a simple test:

```java
@SpringBootTest
@TestPropertySource(properties = {
    "spring.data.redis.host=localhost",
    "spring.data.redis.port=6379"
})
class RedisConnectionTest {
    
    @Autowired
    private RedisTemplate<String, Object> redisTemplate;
    
    @Test
    void testRedisConnection() {
        // Test connection
        redisTemplate.opsForValue().set("test:key", "test-value");
        String value = (String) redisTemplate.opsForValue().get("test:key");
        
        assertThat(value).isEqualTo("test-value");
        
        // Cleanup
        redisTemplate.delete("test:key");
    }
}
```

Run the test:

```bash
# Start Redis first
docker-compose up -d redis

# Run test
./mvnw test -Dtest=RedisConnectionTest
```

## Troubleshooting

### Issue: Could not find spring-boot-starter-data-redis

**Solution:** Update Spring Boot version in pom.xml (the project uses 4.0.3):

```xml
<parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>4.0.3</version>
</parent>
```

### Issue: NoClassDefFoundError for Lettuce/Jedis

**Solution:** Explicitly add the connection pool dependency:

```xml
<!-- For Lettuce (default) -->
<dependency>
    <groupId>io.lettuce</groupId>
    <artifactId>lettuce-core</artifactId>
</dependency>

<!-- OR for Jedis -->
<dependency>
    <groupId>redis.clients</groupId>
    <artifactId>jedis</artifactId>
</dependency>
```

### Issue: Jackson serialization errors

**Solution:** Ensure all DTOs are properly serializable:

```xml
<dependency>
    <groupId>com.fasterxml.jackson.datatype</groupId>
    <artifactId>jackson-datatype-jsr310</artifactId>
</dependency>
```

---

## Complete pom.xml Example

Abbreviated; see the repository `pom.xml` for the full list.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0
         https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    
    <parent>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-starter-parent</artifactId>
        <version>4.0.3</version>
    </parent>
    
    <groupId>com.wheelshiftpro</groupId>
    <artifactId>wheelshiftpro</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <name>WheelShift Pro</name>
    
    <properties>
        <java.version>17</java.version>
    </properties>
    
    <dependencies>
        <!-- Spring Boot Starters -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-web</artifactId>
        </dependency>
        
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-jpa</artifactId>
        </dependency>
        
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-security</artifactId>
        </dependency>
        
        <!-- Redis and Caching -->
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-data-redis</artifactId>
        </dependency>
        
        <dependency>
            <groupId>org.springframework.boot</groupId>
            <artifactId>spring-boot-starter-cache</artifactId>
        </dependency>
        
        <!-- Distributed scheduler locks (Redis) -->
        <dependency>
            <groupId>net.javacrumbs.shedlock</groupId>
            <artifactId>shedlock-spring</artifactId>
            <version>${shedlock.version}</version>
        </dependency>
        <dependency>
            <groupId>net.javacrumbs.shedlock</groupId>
            <artifactId>shedlock-provider-redis-spring</artifactId>
            <version>${shedlock.version}</version>
        </dependency>
        
        <!-- Other dependencies... -->
    </dependencies>
    
    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
            </plugin>
        </plugins>
    </build>
</project>
```
