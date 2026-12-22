package com.wheelshiftpro.service.notifications;

import com.wheelshiftpro.dto.request.notifications.RegisterPushDeviceRequest;
import com.wheelshiftpro.dto.response.notifications.PushDeviceResponse;

import java.util.List;

/** The phones that receive an employee's push notifications. */
public interface PushDeviceService {

    /**
     * Registers the phone for the employee, or refreshes it. A phone that was registered by someone else moves to
     * this employee, so a shared phone only shows the notifications of whoever is signed in.
     */
    PushDeviceResponse register(Long employeeId, RegisterPushDeviceRequest request);

    List<PushDeviceResponse> getDevices(Long employeeId);

    /** @throws com.wheelshiftpro.exception.ResourceNotFoundException when the employee has no such device */
    void unregister(Long employeeId, Long deviceId);

    /** Forgets a phone by its push token (sign-out); an unknown token is ignored. */
    void unregisterToken(String pushToken);
}
