package com.wheelshiftpro.service.push;

import java.util.Map;

/** Sends one notification to one phone. */
public interface PushSender {

    enum Result {
        DELIVERED,
        /** The app was uninstalled or its token replaced: the token never works again. */
        TOKEN_GONE
    }

    /**
     * @param data string pairs the app reads when the notification is opened (which record to show)
     * @throws PushDeliveryException when the push service refuses or cannot be reached (worth retrying)
     */
    Result send(String pushToken, String title, String body, Map<String, String> data);
}
