package com.wheelshiftpro.dto.request;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Optional body of {@code POST /api/v1/auth/logout}, sent by the mobile app to end its session on the server. */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LogoutRequest {

    /** Can no longer be used afterwards. */
    @Size(max = 128, message = "Refresh token is too long")
    private String refreshToken;

    /** The phone's push token; it gets no more push notifications afterwards. */
    @Size(max = 1024, message = "Push token is too long")
    private String pushToken;
}
