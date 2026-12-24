package io.nexus.payment.infrastructure.adapter.in.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.nexus.payment.application.port.in.AuthorizePaymentUseCase;
import io.nexus.payment.domain.model.Authorization.Outcome;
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
public class PaymentRequestKafkaConsumer {

  private static final Logger LOG = LoggerFactory.getLogger(PaymentRequestKafkaConsumer.class);

  private final AuthorizePaymentUseCase authorizePayment;
  private final ObjectMapper json;

  @Inject
  public PaymentRequestKafkaConsumer(AuthorizePaymentUseCase authorizePayment, ObjectMapper json) {
    this.authorizePayment = authorizePayment;
    this.json = json;
  }

  @Incoming("payment-requests-in")
  @Blocking
  public void receive(String payload) throws JsonProcessingException {
    var request = json.readValue(payload, PaymentRequestMessage.class);
    try (var ignored = request.orderId() == null ? null : MDC.putCloseable("orderId", request.orderId().toString())) {
      LOG.info("Received Kafka payment request from channel=payment-requests-in: amount={} {}, requestedOutcome={}",
          request.amount(), request.currency(), request.requestedOutcome());
      if (request.schemaVersion() != 1) {
        LOG.warn("Rejected payment request with unsupported schemaVersion={}", request.schemaVersion());
        throw new IllegalArgumentException("Unsupported payment request schema version");
      }
      authorizePayment.authorize(request.orderId(), request.amount(), request.currency(),
          request.requestedOutcome());
      LOG.info("Processed simulated payment authorization: outcome={}", request.requestedOutcome());
    }
  }

  public record PaymentRequestMessage(UUID orderId, BigDecimal amount, String currency,
      Outcome requestedOutcome, int schemaVersion) {}
}
