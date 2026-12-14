package io.nexus.order.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.order.domain.PurchaseOrder;
import io.nexus.order.domain.PurchaseOrder.PaymentOutcome;
import io.smallrye.reactive.messaging.MutinyEmitter;
import io.smallrye.reactive.messaging.annotations.Blocking;
import io.smallrye.reactive.messaging.kafka.KafkaRecord;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class KafkaOrderEvents {

  private static final Logger LOG = LoggerFactory.getLogger(KafkaOrderEvents.class);

  private final MutinyEmitter<String> emitter;
  private final MutinyEmitter<String> paymentRequests;
  private final OrderPanacheStore orders;
  private final ObjectMapper json;

  @Inject
  public KafkaOrderEvents(@Channel("order-events-out") MutinyEmitter<String> emitter,
      @Channel("payment-requests-out") MutinyEmitter<String> paymentRequests,
      OrderPanacheStore orders, ObjectMapper json) {
    this.emitter = emitter;
    this.paymentRequests = paymentRequests;
    this.orders = orders;
    this.json = json;
  }

  public void publish(OrderEvent event) {
    publish(emitter, "order-events-out", event.orderId(), event);
    LOG.info("Published Kafka event to channel=order-events-out: type={}, eventId={}",
        event.type(), event.eventId());
  }

  public void requestPayment(PurchaseOrder order) {
    var request = new PaymentRequest(order.id(), order.total(), "PEN", order.paymentOutcome(), 1);
    publish(paymentRequests, "payment-requests-out", order.id(), request);
    LOG.info("Published Kafka payment request to channel=payment-requests-out: amount={} {}, requestedOutcome={}",
        request.amount(), request.currency(), request.requestedOutcome());
  }

  @Incoming("payment-results-in")
  @Blocking
  public void receivePayment(String payload) throws JsonProcessingException {
    var result = json.readValue(payload, PaymentResult.class);
    try (var ignored = result.orderId() == null ? null : MDC.putCloseable("orderId", result.orderId().toString())) {
      LOG.info("Received Kafka payment result from channel=payment-results-in: outcome={}, amount={} {}",
          result.outcome(), result.amount(), result.currency());
      if (result.schemaVersion() != 1 || !"PEN".equals(result.currency()) || result.orderId() == null
          || result.amount() == null || result.outcome() == null) {
        LOG.warn("Rejected invalid payment result payload: {}", payload);
        throw new IllegalArgumentException("Invalid payment result");
      }
      orders.recordPayment(result.orderId(), result.amount(), result.outcome());
    }
  }

  private void publish(MutinyEmitter<String> channel, String channelName, UUID orderId, Object event) {
    try {
      String payload = json.writeValueAsString(event);
      LOG.debug("Sending Kafka record to channel={}, key={}", channelName, orderId);
      channel.sendMessage(KafkaRecord.of(orderId.toString(), payload))
          .await().atMost(Duration.ofSeconds(8));
    } catch (JsonProcessingException exception) {
      throw new IllegalStateException("Could not serialize order event", exception);
    }
  }

  @Incoming("order-notifications-in")
  public void notify(String payload) throws JsonProcessingException {
    var event = json.readValue(payload, OrderEvent.class);
    try (var ignored = event.orderId() == null ? null : MDC.putCloseable("orderId", event.orderId().toString())) {
      LOG.info("Received Kafka order notification from channel=order-notifications-in: type={}, eventId={}",
          event.type(), event.eventId());
    }
  }

  public record PaymentRequest(UUID orderId, BigDecimal amount, String currency,
      PaymentOutcome requestedOutcome, int schemaVersion) {}

  public record PaymentResult(UUID orderId, BigDecimal amount, String currency,
      PaymentOutcome outcome, int schemaVersion) {}
}
