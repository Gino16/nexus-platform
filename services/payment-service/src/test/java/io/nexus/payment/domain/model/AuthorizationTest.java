package io.nexus.payment.domain.model;

import static io.nexus.payment.domain.model.Authorization.Outcome.APPROVED;
import static io.nexus.payment.domain.model.Authorization.Outcome.DECLINED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AuthorizationTest {

  @Test
  void normalizesValidPenAmountToTwoDecimalPlaces() {
    // Arrange
    UUID orderId = UUID.randomUUID();

    // Act
    Authorization authorization = new Authorization(orderId, new BigDecimal("25"), "PEN", APPROVED);

    // Assert
    assertEquals(orderId, authorization.orderId());
    assertEquals(new BigDecimal("25.00"), authorization.amount());
    assertEquals("PEN", authorization.currency());
    assertEquals(APPROVED, authorization.outcome());
  }

  @Test
  void rejectsMissingFieldsNegativeAmountOrUnsupportedCurrency() {
    // Arrange
    UUID orderId = UUID.randomUUID();

    // Act & Assert
    assertThrows(IllegalArgumentException.class,
        () -> new Authorization(null, new BigDecimal("10.00"), "PEN", APPROVED));
    assertThrows(IllegalArgumentException.class,
        () -> new Authorization(orderId, null, "PEN", APPROVED));
    assertThrows(IllegalArgumentException.class,
        () -> new Authorization(orderId, new BigDecimal("-0.01"), "PEN", APPROVED));
    assertThrows(IllegalArgumentException.class,
        () -> new Authorization(orderId, new BigDecimal("10.00"), "USD", APPROVED));
    assertThrows(IllegalArgumentException.class,
        () -> new Authorization(orderId, new BigDecimal("10.00"), "PEN", null));
  }

  @Test
  void rejectsAmountWithMoreThanTwoDecimalPlacesOrExcessivePrecision() {
    // Arrange
    UUID orderId = UUID.randomUUID();
    BigDecimal tooManyDecimals = new BigDecimal("10.123");
    BigDecimal excessivePrecision = new BigDecimal("1" + "0".repeat(29) + ".00");

    // Act & Assert
    assertThrows(ArithmeticException.class,
        () -> new Authorization(orderId, tooManyDecimals, "PEN", DECLINED));
    assertThrows(IllegalArgumentException.class,
        () -> new Authorization(orderId, excessivePrecision, "PEN", DECLINED));
  }
}
