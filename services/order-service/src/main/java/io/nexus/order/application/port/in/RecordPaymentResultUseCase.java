package io.nexus.order.application.port.in;

import io.nexus.order.domain.model.PurchaseOrder.PaymentOutcome;
import java.math.BigDecimal;
import java.util.UUID;

public interface RecordPaymentResultUseCase {

  void recordPayment(UUID orderId, BigDecimal amount, PaymentOutcome outcome);
}
