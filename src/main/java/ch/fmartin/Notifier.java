package ch.fmartin;

import com.google.common.base.Throwables;
import org.json.JSONObject;
import org.slf4j.Logger;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Logs errors and sends them through Pushbullet and Gotify, each only when it is configured.
 */
class Notifier {

    // Pushbullet has one fixed endpoint. Tests point this at a local stub server.
    static final String PUSHBULLET_ENDPOINT = "https://api.pushbullet.com/v2/pushes";
    private String pushbulletEndpoint = PUSHBULLET_ENDPOINT;

    private final Logger logger;
    private final String pushbulletApiKey;
    private final String gotifyUrl;
    private final String gotifyToken;
    private final int gotifyPriority;

    Notifier(Logger logger, String pushbulletApiKey, String gotifyUrl, String gotifyToken, int gotifyPriority) {
        this.logger = logger;
        this.pushbulletApiKey = pushbulletApiKey;
        this.gotifyUrl = gotifyUrl;
        this.gotifyToken = gotifyToken;
        this.gotifyPriority = gotifyPriority;
    }

    /**
     * Sends a notification through Pushbullet if the API key is set.
     *
     * @param title   The title of the notification.
     * @param message The message body of the notification.
     */
    void sendPushbulletNotification(String title, String message) {
        if (pushbulletApiKey == null || pushbulletApiKey.isBlank()) {
            logger.debug("Pushbullet API key not set. Skipping notification.");
            return;
        }

        JSONObject json = new JSONObject();
        json.put("type", "note");
        json.put("title", title);
        json.put("body", message);
        postJson("Pushbullet", pushbulletEndpoint, "Access-Token", pushbulletApiKey, json,
                "Error reading response body: {}");
    }

    void sendGotifyNotification(String title, String message) {
        if (gotifyUrl == null || gotifyUrl.isBlank()) {
            logger.debug("Gotify URL not set. Skipping notification.");
            return;
        }
        if (gotifyToken == null || gotifyToken.isBlank()) {
            logger.debug("Gotify token not set. Skipping notification.");
            return;
        }

        String endpoint = gotifyUrl.endsWith("/") ? gotifyUrl + "message" : gotifyUrl + "/message";
        JSONObject json = new JSONObject();
        json.put("title", title);
        json.put("message", message);
        json.put("priority", gotifyPriority);
        postJson("Gotify", endpoint, "X-Gotify-Key", gotifyToken, json,
                "Error reading Gotify response body: {}");
    }

    private void postJson(String serviceName, String endpoint, String authHeader, String authValue,
                          JSONObject json, String readErrorMessage) {
        URL url;
        try {
            url = URI.create(endpoint).toURL();
        } catch (IllegalArgumentException | IOException e) {
            // A URI syntax error can include credentials from the configured URL.
            url = null;
        }
        if (url == null || !("http".equalsIgnoreCase(url.getProtocol()) || "https".equalsIgnoreCase(url.getProtocol()))
                || url.getHost().isEmpty() || url.getPort() > 65535) {
            logger.error("Invalid {} notification URL. Expected an HTTP or HTTPS URL with a host and a valid port.", serviceName);
            return;
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty(authHeader, authValue);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setDoOutput(true);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(json.toString().getBytes(StandardCharsets.UTF_8));
            }

            int responseCode = conn.getResponseCode();
            if (responseCode >= 200 && responseCode < 300) {
                logger.debug(serviceName + " notification sent successfully.");
                return;
            }

            logger.error("Failed to send " + serviceName + " notification. Response Code: {}", responseCode);
            InputStream errorStream = conn.getErrorStream();
            if (errorStream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(errorStream, StandardCharsets.UTF_8))) {
                    StringBuilder responseBody = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        responseBody.append(line);
                    }
                    logger.error("Response body: {}", responseBody.toString());
                } catch (IOException e) {
                    logger.error(readErrorMessage, e.getMessage(), e);
                }
            }
        } catch (IllegalArgumentException e) {
            // The exception message contains the token, so it must not be logged.
            logger.error("Invalid {} token. It must not contain line breaks.", serviceName);
        } catch (IOException e) {
            logger.error("Error sending " + serviceName + " notification: {}", e.getMessage(), e);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    void setPushbulletEndpoint(String pushbulletEndpoint) {
        this.pushbulletEndpoint = pushbulletEndpoint;
    }

    void sendNotifications(String title, String message) {
        sendPushbulletNotification(title, message);
        sendGotifyNotification(title, message);
    }

    /**
     * Centralized method to log errors and send notifications.
     *
     * @param message   The error message to log and send.
     * @param throwable The throwable associated with the error (can be null).
     */
    void logError(String message, Throwable throwable) {
        if (throwable != null) {
            logger.error(message, throwable);
            sendNotifications("SiusData Adapter Error", message + "\n" + Throwables.getStackTraceAsString(throwable));
        } else {
            logError(message); // Delegate to the overloaded method
        }
    }

    /**
     * Overloaded method to log errors without a Throwable.
     *
     * @param message The error message to log and send.
     */
    void logError(String message) {
        logger.error(message);
        sendNotifications("SiusData Adapter Error", message);
    }
}
