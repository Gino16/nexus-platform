package io.nexus.order.infrastructure.adapter.out.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.core.JsonParseException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.nexus.order.infrastructure.config.HttpResilienceProperties;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.CircuitBreakerDefaults;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.ClientCircuitBreakerOverride;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.ClientRetryOverride;
import io.nexus.order.infrastructure.config.HttpResilienceProperties.RetryDefaults;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.WebApplicationException;
import java.io.IOException;
import java.net.ConnectException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class HttpResilienceExecutorTest {

  @Mock
  Supplier<String> supplier;

  @Mock
  Runnable runnable;

  @Test
  void retriesOnConfiguredHttpStatusAndSucceeds() {
    // Arrange
    HttpResilienceExecutor executor = new HttpResilienceExecutor(
        defaultProperties(3, true, 10, 5, 50.0f));
    when(supplier.get())
        .thenThrow(new WebApplicationException(503))
        .thenThrow(new WebApplicationException(502))
        .thenReturn("ok");

    // Act
    String result = executor.execute("catalog-api", supplier);

    // Assert
    assertEquals("ok", result);
    verify(supplier, times(3)).get();
  }

  @Test
  void doesNotRetryOnNonConfiguredHttpStatus() {
    // Arrange
    HttpResilienceExecutor executor = new HttpResilienceExecutor(
        defaultProperties(3, true, 10, 5, 50.0f));
    when(supplier.get()).thenThrow(new WebApplicationException(404));

    // Act
    WebApplicationException exception = assertThrows(
        WebApplicationException.class, () -> executor.execute("catalog-api", supplier));

    // Assert
    assertEquals(404, exception.getResponse().getStatus());
    verify(supplier, times(1)).get();
  }

  @Test
  void retriesOnConfiguredNestedCauseException() {
    // Arrange
    HttpResilienceExecutor executor = new HttpResilienceExecutor(
        defaultProperties(3, true, 10, 5, 50.0f));
    when(supplier.get())
        .thenThrow(new ProcessingException(new ConnectException("Connection refused")))
        .thenReturn("recovered");

    // Act
    String result = executor.execute("catalog-api", supplier);

    // Assert
    assertEquals("recovered", result);
    verify(supplier, times(2)).get();
  }

  @Test
  void doesNotRetryOnIgnoredExceptionEvenInsideCauseChain() {
    // Arrange
    HttpResilienceExecutor executor = new HttpResilienceExecutor(
        defaultProperties(3, true, 10, 5, 50.0f));
    when(supplier.get()).thenThrow(new ProcessingException(new JsonParseException(null, "bad json")));

    // Act
    assertThrows(ProcessingException.class, () -> executor.execute("catalog-api", supplier));

    // Assert
    verify(supplier, times(1)).get();
  }

  @Test
  void opensCircuitBreakerAfterRepeatedTechnicalFailures() {
    // Arrange
    HttpResilienceExecutor executor = new HttpResilienceExecutor(
        defaultProperties(1, true, 4, 2, 50.0f));
    when(supplier.get()).thenThrow(new WebApplicationException(503));

    // Act
    assertThrows(WebApplicationException.class, () -> executor.execute("catalog-api", supplier));
    assertThrows(WebApplicationException.class, () -> executor.execute("catalog-api", supplier));
    CallNotPermittedException rejected = assertThrows(
        CallNotPermittedException.class, () -> executor.execute("catalog-api", supplier));

    // Assert
    assertEquals("catalog-api", rejected.getCausingCircuitBreakerName());
    verify(supplier, times(2)).get();
  }

  @Test
  void circuitBreakerIgnoresBusinessErrorsWithoutOpening() {
    // Arrange
    HttpResilienceExecutor executor = new HttpResilienceExecutor(
        defaultProperties(1, true, 4, 2, 50.0f));
    when(supplier.get())
        .thenThrow(new WebApplicationException(404))
        .thenThrow(new WebApplicationException(409))
        .thenReturn("still-closed");

    // Act
    assertThrows(WebApplicationException.class, () -> executor.execute("inventory-api", supplier));
    assertThrows(WebApplicationException.class, () -> executor.execute("inventory-api", supplier));
    String result = executor.execute("inventory-api", supplier);

    // Assert
    assertEquals("still-closed", result);
    verify(supplier, times(3)).get();
  }

  @Test
  void executesRunnableSuccessfullyWithResilienceWrapper() {
    // Arrange
    HttpResilienceExecutor executor = new HttpResilienceExecutor(
        defaultProperties(2, true, 10, 5, 50.0f));

    // Act
    executor.execute("inventory-api", runnable);

    // Assert
    verify(runnable, times(1)).run();
  }

  @Test
  void failsFastWhenConfiguredExceptionClassDoesNotExist() {
    // Arrange
    HttpResilienceProperties invalidProperties = new TestProperties(
        new TestRetrySection(
            new TestRetryDefaults(true, 3, Duration.ZERO, 1.0,
                Optional.of(List.of(503)),
                Optional.of(List.of("com.example.NonExistentException")),
                Optional.of(List.of())),
            Map.of("catalog-api", EMPTY_RETRY_OVERRIDE)),
        new TestCircuitBreakerSection(
            new TestCircuitBreakerDefaults(true, 10, 5, 50.0f, Duration.ofSeconds(15), 3,
                Optional.of(List.of(503)),
                Optional.of(List.of(IOException.class.getName())),
                Optional.of(List.of())),
            Map.of()));

    // Act & Assert
    assertThrows(IllegalStateException.class, () -> new HttpResilienceExecutor(invalidProperties));
  }

  private static HttpResilienceProperties defaultProperties(int maxAttempts, boolean cbEnabled,
      int slidingWindowSize, int minCalls, float failureRateThreshold) {
    return new TestProperties(
        new TestRetrySection(
            new TestRetryDefaults(true, maxAttempts, Duration.ZERO, 1.0,
                Optional.of(List.of(408, 429, 500, 502, 503, 504)),
                Optional.of(List.of(IOException.class.getName())),
                Optional.of(List.of("com.fasterxml.jackson.core.JsonProcessingException"))),
            Map.of("catalog-api", EMPTY_RETRY_OVERRIDE, "inventory-api", EMPTY_RETRY_OVERRIDE)),
        new TestCircuitBreakerSection(
            new TestCircuitBreakerDefaults(cbEnabled, slidingWindowSize, minCalls,
                failureRateThreshold, Duration.ofSeconds(15), 3,
                Optional.of(List.of(408, 429, 500, 502, 503, 504)),
                Optional.of(List.of(IOException.class.getName())),
                Optional.of(List.of("com.fasterxml.jackson.core.JsonProcessingException"))),
            Map.of("catalog-api", EMPTY_CB_OVERRIDE, "inventory-api", EMPTY_CB_OVERRIDE)));
  }

  private static final ClientRetryOverride EMPTY_RETRY_OVERRIDE = new TestRetryOverride(
      Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
      Optional.empty(), Optional.empty(), Optional.empty());

  private static final ClientCircuitBreakerOverride EMPTY_CB_OVERRIDE = new TestCircuitBreakerOverride(
      Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
      Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());

  private record TestProperties(RetrySection retry, CircuitBreakerSection circuitBreaker)
      implements HttpResilienceProperties {}

  private record TestRetrySection(RetryDefaults defaults, Map<String, ClientRetryOverride> clients)
      implements HttpResilienceProperties.RetrySection {}

  private record TestRetryDefaults(boolean enabled, int maxAttempts, Duration waitDuration,
      double backoffMultiplier, Optional<List<Integer>> retryOnStatuses,
      Optional<List<String>> retryOnExceptions, Optional<List<String>> ignoreExceptions)
      implements HttpResilienceProperties.RetryDefaults {}

  private record TestRetryOverride(Optional<Boolean> enabled, Optional<Integer> maxAttempts,
      Optional<Duration> waitDuration, Optional<Double> backoffMultiplier,
      Optional<List<Integer>> retryOnStatuses, Optional<List<String>> retryOnExceptions,
      Optional<List<String>> ignoreExceptions)
      implements HttpResilienceProperties.ClientRetryOverride {}

  private record TestCircuitBreakerSection(CircuitBreakerDefaults defaults,
      Map<String, ClientCircuitBreakerOverride> clients)
      implements HttpResilienceProperties.CircuitBreakerSection {}

  private record TestCircuitBreakerDefaults(boolean enabled, int slidingWindowSize,
      int minimumNumberOfCalls, float failureRateThreshold, Duration waitDurationInOpenState,
      int permittedNumberOfCallsInHalfOpenState, Optional<List<Integer>> recordOnStatuses,
      Optional<List<String>> recordOnExceptions, Optional<List<String>> ignoreExceptions)
      implements HttpResilienceProperties.CircuitBreakerDefaults {}

  private record TestCircuitBreakerOverride(Optional<Boolean> enabled,
      Optional<Integer> slidingWindowSize, Optional<Integer> minimumNumberOfCalls,
      Optional<Float> failureRateThreshold, Optional<Duration> waitDurationInOpenState,
      Optional<Integer> permittedNumberOfCallsInHalfOpenState,
      Optional<List<Integer>> recordOnStatuses, Optional<List<String>> recordOnExceptions,
      Optional<List<String>> ignoreExceptions)
      implements HttpResilienceProperties.ClientCircuitBreakerOverride {}
}
