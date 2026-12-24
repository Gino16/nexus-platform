package io.nexus.inventory.infrastructure.config;

import io.nexus.inventory.application.port.in.ManageReservationUseCase;
import io.nexus.inventory.application.port.in.ManageStockUseCase;
import io.nexus.inventory.application.port.out.InventoryStore;
import io.nexus.inventory.application.usecase.InventoryService;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;

@ApplicationScoped
public class InventoryConfiguration {

  @Produces
  @ApplicationScoped
  ManageStockUseCase manageStockUseCase(InventoryStore store) {
    return new InventoryService(store);
  }

  @Produces
  @ApplicationScoped
  ManageReservationUseCase manageReservationUseCase(InventoryStore store) {
    return new InventoryService(store);
  }
}
