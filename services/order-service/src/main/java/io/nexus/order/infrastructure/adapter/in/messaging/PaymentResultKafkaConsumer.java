package io.nexus.order.infrastructure.adapter.in.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.order.application.port.in.RecordPaymentResultUseCase;
import io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.UUID;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class PaymentResultKafkaConsumer {

  private static final Logger LOG = LoggerFactory.getLogger(PaymentResultKafkaConsumer.class);

  private final RecordPaymentResultUseCase recordPaymentResult;
  private final ObjectMapper json;

  @Inject
  public PaymentResultKafkaConsumer(RecordPaymentResultUseCase recordPaymentResult,
      ObjectMapper json) {
    this.recordPaymentResult = recordPaymentResult;
    this.json = json;
  }

  @Incoming("payment-results-in")
  @Blocking
  public void receivePayment(String payload) throws JsonProcessingException {
    var result = json.readValue(payload, PaymentResultMessage.class);
    try (var ignored = result.orderId() == null ? null : MDC.putCloseable("orderId", result.orderId().toString())) {
      LOG.info("Received Kafka payment result from channel=payment-results-in: outcome={}, amount={} {}",
          result.outcome(), result.amount(), result.currency());
      if (result.schemaVersion() != 1 || !"PEN".equals(result.currency()) || result.orderId() == null
          || result.amount() == null || result.outcome() == null) {
        LOG.warn("Rejected invalid payment result payload: {}", payload);
        throw new IllegalArgumentException("Invalid payment result");
      }
      recordPaymentResult.recordPayment(result.orderId(), result.amount(), result.outcome());
    }
  }

  public record PaymentResultMessage(UUID orderId, BigDecimal amount, String currency,
      PaymentOutcome outcome, int schemaVersion) {}
}
