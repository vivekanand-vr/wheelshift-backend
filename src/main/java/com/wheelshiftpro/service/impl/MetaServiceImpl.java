package com.wheelshiftpro.service.impl;

import com.wheelshiftpro.dto.response.meta.EnumValueResponse;
import com.wheelshiftpro.dto.response.meta.FileTypeInfoResponse;
import com.wheelshiftpro.enums.AuditCategory;
import com.wheelshiftpro.enums.AuditLevel;
import com.wheelshiftpro.enums.CarStatus;
import com.wheelshiftpro.enums.ClientStatus;
import com.wheelshiftpro.enums.CoolingSystem;
import com.wheelshiftpro.enums.EmployeeStatus;
import com.wheelshiftpro.enums.FileStatus;
import com.wheelshiftpro.enums.FileType;
import com.wheelshiftpro.enums.FuelType;
import com.wheelshiftpro.enums.InquiryStatus;
import com.wheelshiftpro.enums.MotorcycleStatus;
import com.wheelshiftpro.enums.MotorcycleVehicleType;
import com.wheelshiftpro.enums.PaymentMethod;
import com.wheelshiftpro.enums.PrincipalType;
import com.wheelshiftpro.enums.RecipientType;
import com.wheelshiftpro.enums.ReservationStatus;
import com.wheelshiftpro.enums.TaskPriority;
import com.wheelshiftpro.enums.TaskStatus;
import com.wheelshiftpro.enums.TransactionType;
import com.wheelshiftpro.enums.TransmissionType;
import com.wheelshiftpro.enums.VehicleType;
import com.wheelshiftpro.enums.notifications.NotificationChannel;
import com.wheelshiftpro.enums.notifications.NotificationEventType;
import com.wheelshiftpro.enums.notifications.NotificationFrequency;
import com.wheelshiftpro.enums.notifications.NotificationSeverity;
import com.wheelshiftpro.enums.notifications.NotificationStatus;
import com.wheelshiftpro.enums.rbac.AccessLevel;
import com.wheelshiftpro.enums.rbac.ResourceType;
import com.wheelshiftpro.enums.rbac.RoleType;
import com.wheelshiftpro.enums.rbac.ScopeEffect;
import com.wheelshiftpro.enums.rbac.ScopeType;
import com.wheelshiftpro.enums.rbac.SubjectType;
import com.wheelshiftpro.service.MetaService;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class MetaServiceImpl implements MetaService {

    /** Enums exposed to clients. Add new user-facing enums here. */
    private static final List<Class<? extends Enum<?>>> ENUMS = List.of(
            // inventory
            CarStatus.class, MotorcycleStatus.class, MotorcycleVehicleType.class, VehicleType.class,
            FuelType.class, TransmissionType.class, CoolingSystem.class,
            // people
            ClientStatus.class, EmployeeStatus.class,
            // sales pipeline & finance
            InquiryStatus.class, ReservationStatus.class, PaymentMethod.class, TransactionType.class,
            // operations
            TaskStatus.class, TaskPriority.class,
            // files & audit
            FileType.class, FileStatus.class, AuditCategory.class, AuditLevel.class,
            // notifications
            RecipientType.class, PrincipalType.class, NotificationChannel.class, NotificationEventType.class,
            NotificationFrequency.class, NotificationSeverity.class, NotificationStatus.class,
            // rbac
            RoleType.class, AccessLevel.class, ResourceType.class, SubjectType.class, ScopeType.class,
            ScopeEffect.class);

    private static final Map<String, List<EnumValueResponse>> CATALOG = buildCatalog();

    private static final List<FileTypeInfoResponse> FILE_TYPES = Arrays.stream(FileType.values())
            .map(t -> FileTypeInfoResponse.builder()
                    .type(t.name())
                    .description(t.getDescription())
                    .allowedExtensions(t.getAllowedExtensions())
                    .allowedMimeTypes(t.getAllowedMimeTypes())
                    .maxSizeBytes(t.getMaxSizeBytes())
                    .build())
            .toList();

    @Override
    public Map<String, List<EnumValueResponse>> getEnums() {
        return CATALOG;
    }

    @Override
    public List<FileTypeInfoResponse> getFileTypes() {
        return FILE_TYPES;
    }

    private static Map<String, List<EnumValueResponse>> buildCatalog() {
        Map<String, List<EnumValueResponse>> catalog = new LinkedHashMap<>();
        for (Class<? extends Enum<?>> type : ENUMS) {
            List<EnumValueResponse> values = Arrays.stream(type.getEnumConstants())
                    .map(c -> new EnumValueResponse(c.name(), label(c.name())))
                    .toList();
            catalog.put(type.getSimpleName(), values);
        }
        return Collections.unmodifiableMap(catalog);
    }

    /** {@code IN_PROGRESS} → {@code In progress}. */
    static String label(String constant) {
        String words = constant.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }
}
