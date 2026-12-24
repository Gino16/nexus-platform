package io.nexus.order.infrastructure.adapter.in.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

@ApplicationScoped
public class OrderNotificationKafkaConsumer {

  private static final Logger LOG = LoggerFactory.getLogger(OrderNotificationKafkaConsumer.class);

  private final ObjectMapper json;

  @Inject
  public OrderNotificationKafkaConsumer(ObjectMapper json) {
    this.json = json;
  }

  @Incoming("order-notifications-in")
  public void notify(String payload) throws JsonProcessingException {
    var event = json.readValue(payload, OrderNotificationMessage.class);
    try (var ignored = event.orderId() == null ? null : MDC.putCloseable("orderId", event.orderId().toString())) {
      LOG.info("Received Kafka order notification from channel=order-notifications-in: type={}, eventId={}",
          event.type(), event.eventId());
    }
  }

  public record OrderNotificationMessage(UUID eventId, UUID orderId, String type,
      OffsetDateTime occurredAt, int schemaVersion) {}
}
