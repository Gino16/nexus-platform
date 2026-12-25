package io.nexus.order.infrastructure.config;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@ConfigMapping(prefix = "nexus.resilience")
public interface HttpResilienceProperties {

  RetrySection retry();

  CircuitBreakerSection circuitBreaker();

  interface RetrySection {

    RetryDefaults defaults();

    Map<String, ClientRetryOverride> clients();
  }

  interface RetryDefaults {

    @WithDefault("true")
    boolean enabled();

    @WithDefault("3")
    int maxAttempts();

    @WithDefault("200ms")
    Duration waitDuration();

    @WithDefault("2.0")
    double backoffMultiplier();

    Optional<List<Integer>> retryOnStatuses();

    Optional<List<String>> retryOnExceptions();

    Optional<List<String>> ignoreExceptions();
  }

  interface ClientRetryOverride {

    Optional<Boolean> enabled();

    Optional<Integer> maxAttempts();

    Optional<Duration> waitDuration();

    Optional<Double> backoffMultiplier();

    Optional<List<Integer>> retryOnStatuses();

    Optional<List<String>> retryOnExceptions();

    Optional<List<String>> ignoreExceptions();
  }

  interface CircuitBreakerSection {

    CircuitBreakerDefaults defaults();

    Map<String, ClientCircuitBreakerOverride> clients();
  }

  interface CircuitBreakerDefaults {

    @WithDefault("true")
    boolean enabled();

    @WithDefault("10")
    int slidingWindowSize();

    @WithDefault("5")
    int minimumNumberOfCalls();

    @WithDefault("50.0")
    float failureRateThreshold();

    @WithDefault("15s")
    Duration waitDurationInOpenState();

    @WithDefault("3")
    int permittedNumberOfCallsInHalfOpenState();

    Optional<List<Integer>> recordOnStatuses();

    Optional<List<String>> recordOnExceptions();

    Optional<List<String>> ignoreExceptions();
  }

  interface ClientCircuitBreakerOverride {

    Optional<Boolean> enabled();

    Optional<Integer> slidingWindowSize();

    Optional<Integer> minimumNumberOfCalls();

    Optional<Float> failureRateThreshold();

    Optional<Duration> waitDurationInOpenState();

    Optional<Integer> permittedNumberOfCallsInHalfOpenState();

    Optional<List<Integer>> recordOnStatuses();

    Optional<List<String>> recordOnExceptions();

    Optional<List<String>> ignoreExceptions();
  }
}
