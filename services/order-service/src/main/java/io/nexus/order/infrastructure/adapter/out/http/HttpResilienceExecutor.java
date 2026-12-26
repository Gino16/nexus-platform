package io.nexus.order.infrastructure.adapter.out.http;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.SlidingWindowType;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import io.nexus.order.infrastructure.config.HttpResilienceProperties;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.CircuitBreakerDefaults;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.ClientCircuitBreakerOverride;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.ClientRetryOverride;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.RetryDefaults;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.WebApplicationException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@ApplicationScoped
public class HttpResilienceExecutor {

  private static final Logger LOG = LoggerFactory.getLogger(HttpResilienceExecutor.class);

  private final HttpResilienceProperties properties;
  private final RetryRegistry retryRegistry;
  private final CircuitBreakerRegistry circuitBreakerRegistry;
  private final Map<String, ResolvedRetry> retries = new ConcurrentHashMap<>();
  private final Map<String, ResolvedCircuitBreaker> circuitBreakers = new ConcurrentHashMap<>();

  @Inject
  public HttpResilienceExecutor(HttpResilienceProperties properties) {
    this.properties = properties;
    this.retryRegistry = RetryRegistry.ofDefaults();
    this.circuitBreakerRegistry = CircuitBreakerRegistry.ofDefaults();

    // Validate and register all configured clients eagerly at startup.
    Set<String> configuredClients = new HashSet<>();
    configuredClients.addAll(properties.retry().clients().keySet());
    configuredClients.addAll(properties.circuitBreaker().clients().keySet());
    configuredClients.forEach(client -> {
      getOrCreateRetry(client);
      getOrCreateCircuitBreaker(client);
    });
  }

  public <T> T execute(String clientName, Supplier<T> action) {
    Supplier<T> decorated = action;
    ResolvedRetry retryPolicy = getOrCreateRetry(clientName);
    if (retryPolicy.enabled() && retryPolicy.maxAttempts() > 1) {
      decorated = Retry.decorateSupplier(retryPolicy.retry(), decorated);
    }
    ResolvedCircuitBreaker cbPolicy = getOrCreateCircuitBreaker(clientName);
    if (cbPolicy.enabled()) {
      decorated = CircuitBreaker.decorateSupplier(cbPolicy.circuitBreaker(), decorated);
    }
    return decorated.get();
  }

  public void execute(String clientName, Runnable action) {
    Runnable decorated = action;
    ResolvedRetry retryPolicy = getOrCreateRetry(clientName);
    if (retryPolicy.enabled() && retryPolicy.maxAttempts() > 1) {
      decorated = Retry.decorateRunnable(retryPolicy.retry(), decorated);
    }
    ResolvedCircuitBreaker cbPolicy = getOrCreateCircuitBreaker(clientName);
    if (cbPolicy.enabled()) {
      decorated = CircuitBreaker.decorateRunnable(cbPolicy.circuitBreaker(), decorated);
    }
    decorated.run();
  }

  private ResolvedRetry getOrCreateRetry(String clientName) {
    return retries.computeIfAbsent(clientName, this::createRetryPolicy);
  }

  private ResolvedCircuitBreaker getOrCreateCircuitBreaker(String clientName) {
    return circuitBreakers.computeIfAbsent(clientName, this::createCircuitBreakerPolicy);
  }

  private ResolvedRetry createRetryPolicy(String clientName) {
    RetryDefaults defaults = properties.retry().defaults();
    ClientRetryOverride override = properties.retry().clients().get(clientName);

    boolean enabled = override != null && override.enabled().isPresent()
        ? override.enabled().get()
        : defaults.enabled();
    int maxAttempts = override != null && override.maxAttempts().isPresent()
        ? override.maxAttempts().get()
        : defaults.maxAttempts();
    Duration waitDuration = override != null && override.waitDuration().isPresent()
        ? override.waitDuration().get()
        : defaults.waitDuration();
    double backoffMultiplier = override != null && override.backoffMultiplier().isPresent()
        ? override.backoffMultiplier().get()
        : defaults.backoffMultiplier();
    Set<Integer> retryOnStatuses = Set.copyOf(
        override != null && override.retryOnStatuses().isPresent()
            ? override.retryOnStatuses().get()
            : defaults.retryOnStatuses().orElse(List.of()));
    List<Class<? extends Throwable>> retryOnExceptions = resolveExceptionClasses(
        override != null && override.retryOnExceptions().isPresent()
            ? override.retryOnExceptions().get()
            : defaults.retryOnExceptions().orElse(List.of()));
    List<Class<? extends Throwable>> ignoreExceptions = resolveExceptionClasses(
        override != null && override.ignoreExceptions().isPresent()
            ? override.ignoreExceptions().get()
            : defaults.ignoreExceptions().orElse(List.of()));

    if (maxAttempts < 1) {
      throw new IllegalStateException(
          "max-attempts must be at least 1 for retry client " + clientName);
    }
    if (waitDuration.isNegative()) {
      throw new IllegalStateException(
          "wait-duration must not be negative for retry client " + clientName);
    }

    IntervalFunction intervalFunction;
    if (waitDuration.isZero()) {
      intervalFunction = attempt -> 0L;
    } else if (backoffMultiplier > 1.0) {
      intervalFunction = IntervalFunction.ofExponentialBackoff(waitDuration, backoffMultiplier);
    } else {
      intervalFunction = IntervalFunction.of(waitDuration);
    }

    Predicate<Throwable> retryPredicate = buildFailurePredicate(
        retryOnStatuses, retryOnExceptions, ignoreExceptions);

    RetryConfig config = RetryConfig.custom()
        .maxAttempts(maxAttempts)
        .intervalFunction(intervalFunction)
        .retryOnException(retryPredicate)
        .build();

    Retry retry = retryRegistry.retry(clientName, config);
    retry.getEventPublisher().onRetry(event -> {
      Throwable failure = event.getLastThrowable();
      Integer status = extractHttpStatus(failure);
      LOG.warn("Retrying HTTP call to client={}: attempt={}/{}, httpStatus={}, error={}: {}",
          clientName, event.getNumberOfRetryAttempts(), maxAttempts - 1,
          status == null ? "n/a" : status,
          failure == null ? "unknown" : failure.getClass().getSimpleName(),
          failure == null ? "" : failure.getMessage());
    });

    LOG.info("Configured HTTP retry policy for client={}: enabled={}, maxAttempts={}, "
            + "waitDuration={}, backoffMultiplier={}, retryOnStatuses={}, retryOnExceptions={}",
        clientName, enabled, maxAttempts, waitDuration, backoffMultiplier,
        retryOnStatuses, retryOnExceptions.stream().map(Class::getName).toList());

    return new ResolvedRetry(enabled, maxAttempts, retry);
  }

  private ResolvedCircuitBreaker createCircuitBreakerPolicy(String clientName) {
    CircuitBreakerDefaults defaults = properties.circuitBreaker().defaults();
    ClientCircuitBreakerOverride override = properties.circuitBreaker().clients().get(clientName);

    boolean enabled = override != null && override.enabled().isPresent()
        ? override.enabled().get()
        : defaults.enabled();
    int slidingWindowSize = override != null && override.slidingWindowSize().isPresent()
        ? override.slidingWindowSize().get()
        : defaults.slidingWindowSize();
    int minimumNumberOfCalls = override != null && override.minimumNumberOfCalls().isPresent()
        ? override.minimumNumberOfCalls().get()
        : defaults.minimumNumberOfCalls();
    float failureRateThreshold = override != null && override.failureRateThreshold().isPresent()
        ? override.failureRateThreshold().get()
        : defaults.failureRateThreshold();
    Duration waitDurationInOpenState = override != null && override.waitDurationInOpenState().isPresent()
        ? override.waitDurationInOpenState().get()
        : defaults.waitDurationInOpenState();
    int permittedCallsInHalfOpen = override != null
        && override.permittedNumberOfCallsInHalfOpenState().isPresent()
        ? override.permittedNumberOfCallsInHalfOpenState().get()
        : defaults.permittedNumberOfCallsInHalfOpenState();
    Set<Integer> recordOnStatuses = Set.copyOf(
        override != null && override.recordOnStatuses().isPresent()
            ? override.recordOnStatuses().get()
            : defaults.recordOnStatuses().orElse(List.of()));
    List<Class<? extends Throwable>> recordOnExceptions = resolveExceptionClasses(
        override != null && override.recordOnExceptions().isPresent()
            ? override.recordOnExceptions().get()
            : defaults.recordOnExceptions().orElse(List.of()));
    List<Class<? extends Throwable>> ignoreExceptions = resolveExceptionClasses(
        override != null && override.ignoreExceptions().isPresent()
            ? override.ignoreExceptions().get()
            : defaults.ignoreExceptions().orElse(List.of()));

    Predicate<Throwable> technicalFailure = buildFailurePredicate(
        recordOnStatuses, recordOnExceptions, ignoreExceptions);

    CircuitBreakerConfig config = CircuitBreakerConfig.custom()
        .slidingWindowType(SlidingWindowType.COUNT_BASED)
        .slidingWindowSize(slidingWindowSize)
        .minimumNumberOfCalls(minimumNumberOfCalls)
        .failureRateThreshold(failureRateThreshold)
        .waitDurationInOpenState(waitDurationInOpenState)
        .permittedNumberOfCallsInHalfOpenState(permittedCallsInHalfOpen)
        .recordException(technicalFailure)
        .ignoreException(technicalFailure.negate())
        .build();

    CircuitBreaker circuitBreaker = circuitBreakerRegistry.circuitBreaker(clientName, config);
    circuitBreaker.getEventPublisher()
        .onStateTransition(event -> LOG.warn("Circuit breaker state transition for client={}: {}",
            clientName, event.getStateTransition()))
        .onCallNotPermitted(event -> LOG.warn("Circuit breaker rejected HTTP call for client={}",
            clientName));

    LOG.info("Configured HTTP circuit breaker for client={}: enabled={}, slidingWindowSize={}, "
            + "minimumCalls={}, failureRateThreshold={}%, waitInOpen={}, halfOpenCalls={}, "
            + "recordOnStatuses={}, recordOnExceptions={}",
        clientName, enabled, slidingWindowSize, minimumNumberOfCalls, failureRateThreshold,
        waitDurationInOpenState, permittedCallsInHalfOpen,
        recordOnStatuses, recordOnExceptions.stream().map(Class::getName).toList());

    return new ResolvedCircuitBreaker(enabled, circuitBreaker);
  }

  private static Predicate<Throwable> buildFailurePredicate(
      Set<Integer> targetStatuses,
      List<Class<? extends Throwable>> targetExceptions,
      List<Class<? extends Throwable>> ignoreExceptions) {
    return throwable -> {
      if (throwable == null) {
        return false;
      }
      if (matchesAnyException(throwable, ignoreExceptions)) {
        return false;
      }
      Integer httpStatus = extractHttpStatus(throwable);
      if (httpStatus != null) {
        return targetStatuses.contains(httpStatus);
      }
      return matchesAnyException(throwable, targetExceptions);
    };
  }

  private static Integer extractHttpStatus(Throwable throwable) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    Throwable current = throwable;
    while (current != null && visited.add(current)) {
      if (current instanceof WebApplicationException webException
          && webException.getResponse() != null) {
        return webException.getResponse().getStatus();
      }
      current = current.getCause();
    }
    return null;
  }

  private static boolean matchesAnyException(Throwable throwable,
      List<Class<? extends Throwable>> exceptionTypes) {
    if (exceptionTypes.isEmpty()) {
      return false;
    }
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    Throwable current = throwable;
    while (current != null && visited.add(current)) {
      for (Class<? extends Throwable> type : exceptionTypes) {
        if (type.isInstance(current)) {
          return true;
        }
      }
      current = current.getCause();
    }
    return false;
  }

  private static List<Class<? extends Throwable>> resolveExceptionClasses(List<String> classNames) {
    List<Class<? extends Throwable>> resolved = new ArrayList<>();
    for (String raw : classNames) {
      String name = raw.trim();
      if (name.isEmpty()) {
        continue;
      }
      try {
        Class<?> loaded = Class.forName(name);
        if (!Throwable.class.isAssignableFrom(loaded)) {
          throw new IllegalStateException("Configured resilience class is not a Throwable: " + name);
        }
        resolved.add(loaded.asSubclass(Throwable.class));
      } catch (ClassNotFoundException exception) {
        throw new IllegalStateException(
            "Configured resilience exception class not found: " + name, exception);
      }
    }
    return List.copyOf(resolved);
  }

  private record ResolvedRetry(boolean enabled, int maxAttempts, Retry retry) {}

  private record ResolvedCircuitBreaker(boolean enabled, CircuitBreaker circuitBreaker) {}
}
