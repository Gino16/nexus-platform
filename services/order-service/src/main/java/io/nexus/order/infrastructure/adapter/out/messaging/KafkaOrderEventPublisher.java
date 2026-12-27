package io.nexus.order.infrastructure.adapter.out.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.order.application.port.out.OrderEventPublisher;
import io.nexus.order.domain.model.PurchaseOrder;
import io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome;
import io.smallrye.reactive.messaging.MutinyEmitter;
import io.smallrye.reactive.messaging.kafka.KafkaRecord;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class KafkaOrderEventPublisher implements OrderEventPublisher {

  private static final Logger LOG = LoggerFactory.getLogger(KafkaOrderEventPublisher.class);

  private final MutinyEmitter<String> orderEvents;
  private final MutinyEmitter<String> paymentRequests;
  private final ObjectMapper json;

  @Inject
  public KafkaOrderEventPublisher(@Channel("order-events-out") MutinyEmitter<String> orderEvents,
      @Channel("payment-requests-out") MutinyEmitter<String> paymentRequests,
      ObjectMapper json) {
    this.orderEvents = orderEvents;
    this.paymentRequests = paymentRequests;
    this.json = json;
  }

  @Override
  public void publishPaymentRequested(PurchaseOrder order) {
    var request = new PaymentRequestMessage(order.id(), order.total(), "PEN", order.paymentOutcome(), 1);
    publish(paymentRequests, "payment-requests-out", order.id(), request);
    LOG.info("Published Kafka payment request to channel=payment-requests-out: amount={} {}, requestedOutcome={}",
        request.amount(), request.currency(), request.requestedOutcome());
  }

  @Override
  public void publishOrderEvent(UUID orderId, String eventType, OffsetDateTime occurredAt) {
    var event = new OrderEventMessage(orderId, orderId, eventType, occurredAt, 1);
    publish(orderEvents, "order-events-out", orderId, event);
    LOG.info("Published Kafka event to channel=order-events-out: type={}, eventId={}",
        event.type(), event.eventId());
  }

  private void publish(MutinyEmitter<String> channel, String channelName, UUID orderId, Object event) {
    try {
      String payload = json.writeValueAsString(event);
      String correlationId = MDC.get("correlationId");
      if (correlationId == null || correlationId.isBlank()) {
        correlationId = orderId.toString();
      }
      LOG.debug("Sending Kafka record to channel={}, key={}", channelName, orderId);
      channel.sendMessage(KafkaRecord.of(orderId.toString(), payload)
              .withHeader("X-Correlation-Id", correlationId))
          .await().atMost(Duration.ofSeconds(8));
    } catch (JsonProcessingException exception) {
      throw new IllegalStateException("Could not serialize order event", exception);
    }
  }

  public record OrderEventMessage(UUID eventId, UUID orderId, String type,
      OffsetDateTime occurredAt, int schemaVersion) {}

  public record PaymentRequestMessage(UUID orderId, BigDecimal amount, String currency,
      PaymentOutcome requestedOutcome, int schemaVersion) {}
}
