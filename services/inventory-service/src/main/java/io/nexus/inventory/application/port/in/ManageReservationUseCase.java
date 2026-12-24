package io.nexus.inventory.application.port.in;

import io.nexus.inventory.domain.model.Reservation;
import java.util.List;
import java.util.UUID;

public interface ManageReservationUseCase {

  Reservation reserve(UUID orderId, List<Reservation.Line> lines);

  Reservation getReservation(UUID orderId);

  Reservation release(UUID orderId);

  Reservation confirm(UUID orderId);
}
