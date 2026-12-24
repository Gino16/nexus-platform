package io.nexus.inventory.application.port.in;

import io.nexus.inventory.domain.model.Stock;
import java.util.UUID;

public interface ManageStockUseCase {

  Stock register(UUID productId, int quantity);

  Stock getStock(UUID productId);

  Stock adjust(UUID productId, int delta);
}
