package io.nexus.order.infrastructure.adapter.in.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.header.Header;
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
  public void notify(ConsumerRecord<String, String> record) throws JsonProcessingException {
    var event = json.readValue(record.value(), OrderNotificationMessage.class);
    String correlationId = resolveCorrelationId(record, event.orderId());
    try (var ignoredOrder = event.orderId() == null ? null : MDC.putCloseable("orderId", event.orderId().toString());
         var ignoredCorrelation = MDC.putCloseable("correlationId", correlationId)) {
      LOG.info("Received Kafka order notification from channel=order-notifications-in: type={}, eventId={}",
          event.type(), event.eventId());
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

  public record OrderNotificationMessage(UUID eventId, UUID orderId, String type,
      OffsetDateTime occurredAt, int schemaVersion) {}
}
