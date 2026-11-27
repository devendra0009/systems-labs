package com.systemslab.flashsale.service;

import com.systemslab.flashsale.lab.LabVersion;
import com.systemslab.flashsale.web.ReservationResponse;
import org.springframework.stereotype.Component;

/**
 * v1.5 only — lock wraps full transactional reserve (including commit).
 */
@Component
public class JvmSyncReservationGate {

  private final ReservationService reservationService;
  private final Object lock = new Object();

  public JvmSyncReservationGate(ReservationService reservationService) {
    this.reservationService = reservationService;
  }

  public ReservationResponse reserve(LabVersion version) {
    if (version != LabVersion.v15) {
      return reservationService.reserve(version);
    }
    synchronized (lock) {
      return reservationService.reserve(version);
    }
  }
}
