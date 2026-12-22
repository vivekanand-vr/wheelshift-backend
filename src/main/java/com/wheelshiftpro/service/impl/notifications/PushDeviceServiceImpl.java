package com.wheelshiftpro.service.impl.notifications;

import com.wheelshiftpro.dto.request.notifications.RegisterPushDeviceRequest;
import com.wheelshiftpro.dto.response.notifications.PushDeviceResponse;
import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.entity.notifications.PushDevice;
import com.wheelshiftpro.exception.ResourceNotFoundException;
import com.wheelshiftpro.repository.EmployeeRepository;
import com.wheelshiftpro.repository.notifications.PushDeviceRepository;
import com.wheelshiftpro.service.notifications.PushDeviceService;
import com.wheelshiftpro.utils.SecretTokens;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class PushDeviceServiceImpl implements PushDeviceService {

    private final PushDeviceRepository pushDeviceRepository;
    private final EmployeeRepository employeeRepository;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PushDeviceResponse register(Long employeeId, RegisterPushDeviceRequest request) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> new ResourceNotFoundException("Employee", "id", employeeId));
        String token = request.getToken().trim();
        String hash = SecretTokens.hash(token);

        PushDevice device = pushDeviceRepository.findByTokenHash(hash).orElseGet(PushDevice::new);
        device.setToken(token);
        device.setTokenHash(hash);
        device.setEmployee(employee);
        device.setTokenVersion(employee.getTokenVersion());
        device.setPlatform(request.getPlatform());
        device.setDeviceName(request.getDeviceName());
        device.setRegisteredAt(LocalDateTime.now());
        PushDevice saved = pushDeviceRepository.save(device);
        log.info("Push device {} registered for employee {}", saved.getId(), employeeId);
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PushDeviceResponse> getDevices(Long employeeId) {
        return pushDeviceRepository.findReachable(employeeId).stream().map(PushDeviceServiceImpl::toResponse).toList();
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unregister(Long employeeId, Long deviceId) {
        if (pushDeviceRepository.deleteOwn(deviceId, employeeId) == 0) {
            throw new ResourceNotFoundException("PushDevice", "id", deviceId);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void unregisterToken(String pushToken) {
        pushDeviceRepository.deleteByTokenHash(SecretTokens.hash(pushToken.trim()));
    }

    private static PushDeviceResponse toResponse(PushDevice device) {
        return PushDeviceResponse.builder()
                .id(device.getId())
                .platform(device.getPlatform())
                .deviceName(device.getDeviceName())
                .registeredAt(device.getRegisteredAt())
                .build();
    }
}
