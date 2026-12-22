package com.wheelshiftpro.entity.notifications;

import com.wheelshiftpro.entity.Employee;
import com.wheelshiftpro.enums.notifications.PushPlatform;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** A phone registered for push notifications (V47): one row per app installation. */
@Entity
@Table(name = "push_devices")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PushDevice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Whoever registered on this phone last. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "employee_id", nullable = false, foreignKey = @ForeignKey(name = "fk_push_device_employee"))
    private Employee employee;

    /** Firebase Cloud Messaging registration token. */
    @Column(name = "token", length = 1024, nullable = false)
    private String token;

    /** Hex SHA-256 of the token, for the unique key. */
    @Column(name = "token_hash", length = 64, nullable = false, unique = true)
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", length = 10, nullable = false)
    private PushPlatform platform;

    @Column(name = "device_name", length = 128)
    private String deviceName;

    /**
     * {@code Employee.tokenVersion} at registration. Once it differs the phone's session was revoked, and it gets
     * no notifications until the app registers again.
     */
    @Column(name = "token_version", nullable = false)
    private int tokenVersion;

    @Column(name = "registered_at", nullable = false)
    private LocalDateTime registeredAt;
}
