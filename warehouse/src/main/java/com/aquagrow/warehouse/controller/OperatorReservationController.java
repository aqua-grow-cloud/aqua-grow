package com.aquagrow.warehouse.controller;

import com.aquagrow.warehouse.dto.ReservationRequest;
import com.aquagrow.warehouse.dto.ReservationResponse;
import com.aquagrow.warehouse.security.OperatorScope;
import com.aquagrow.warehouse.service.ReservationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The operator holds stock for companies. Setting a reservation states its new size, so repeating it changes
 * nothing, and it moves no stock: it takes no Idempotency-Key.
 */
@RestController
@RequestMapping("/api/operator/reservations")
@RequiredArgsConstructor
public class OperatorReservationController {

    private final ReservationService reservationService;

    @GetMapping
    public List<ReservationResponse> list() {
        return OperatorScope.call(reservationService::findAll);
    }

    /** @return every reservation, after the change */
    @PutMapping
    public List<ReservationResponse> set(@RequestBody ReservationRequest request) {
        return OperatorScope.call(() -> {
            reservationService.setReservation(request.companyId(), request.feedType(), request.kg());
            return reservationService.findAll();
        });
    }
}
