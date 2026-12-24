package io.nexus.order.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

public interface CatalogPort {

  BigDecimal activePrice(UUID productId);
}
