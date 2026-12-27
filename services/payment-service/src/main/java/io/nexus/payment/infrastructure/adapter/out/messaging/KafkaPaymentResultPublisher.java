package io.nexus.payment.infrastructure.adapter.out.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.payment.application.port.out.PaymentResultPublisher;
import io.nexus.payment.domain.model.Authorization;
import io.nexus.payment.domain.model.Authorization.Outcome;
import io.smallrye.reactive.messaging.MutinyEmitter;
import io.smallrye.reactive.messaging.kafka.KafkaRecord;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class KafkaPaymentResultPublisher implements PaymentResultPublisher {

  private static final Logger LOG = LoggerFactory.getLogger(KafkaPaymentResultPublisher.class);

  private final MutinyEmitter<String> results;
  private final ObjectMapper json;

  @Inject
  public KafkaPaymentResultPublisher(@Channel("payment-results-out") MutinyEmitter<String> results,
      ObjectMapper json) {
    this.results = results;
    this.json = json;
  }

  @Override
  public void publish(Authorization authorization) {
    var result = new PaymentResultMessage(authorization.orderId(), authorization.amount(),
        authorization.currency(), authorization.outcome(), 1);
    try (var ignored = MDC.putCloseable("orderId", result.orderId().toString())) {
      String payload = json.writeValueAsString(result);
      String correlationId = MDC.get("correlationId");
      if (correlationId == null || correlationId.isBlank()) {
        correlationId = result.orderId().toString();
      }
      results.sendMessage(KafkaRecord.of(result.orderId().toString(), payload)
              .withHeader("X-Correlation-Id", correlationId))
          .await().atMost(Duration.ofSeconds(8));
      LOG.info("Published Kafka payment result to channel=payment-results-out: outcome={}, amount={} {}",
          result.outcome(), result.amount(), result.currency());
    } catch (JsonProcessingException exception) {
      throw new IllegalStateException("Could not serialize payment result", exception);
    }
  }

  public record PaymentResultMessage(UUID orderId, BigDecimal amount, String currency,
      Outcome outcome, int schemaVersion) {}
}
