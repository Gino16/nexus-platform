package io.nexus.order.infrastructure.adapter.in.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.order.application.port.in.RecordPaymentResultUseCase;
import io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome;
import io.smallrye.reactive.messaging.annotations.Blocking;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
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
  public void receivePayment(ConsumerRecord<String, String> record) throws JsonProcessingException {
    String payload = record.value();
    var result = json.readValue(payload, PaymentResultMessage.class);
    String correlationId = resolveCorrelationId(record, result.orderId());
    try (var ignoredOrder = result.orderId() == null ? null : MDC.putCloseable("orderId", result.orderId().toString());
         var ignoredCorrelation = MDC.putCloseable("correlationId", correlationId)) {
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

  private static String resolveCorrelationId(ConsumerRecord<String, String> record, UUID orderId) {
    Header header = record.headers().lastHeader("X-Correlation-Id");
    if (header != null && header.value() != null) {
      String value = new String(header.value(), StandardCharsets.UTF_8).trim();
      if (!value.isEmpty()) {
        return value;
      }
    }
    return orderId != null ? orderId.toString() : UUID.randomUUID().toString();
  }

  public record PaymentResultMessage(UUID orderId, BigDecimal amount, String currency,
      PaymentOutcome outcome, int schemaVersion) {}
}
