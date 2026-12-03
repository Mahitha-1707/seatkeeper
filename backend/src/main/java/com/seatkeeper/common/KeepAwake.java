package com.seatkeeper.common;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Render's free plan puts a service to sleep after 15 minutes without outside traffic, and the next
 * visitor then waits about a minute. This asks the service for its own health through its public
 * address every 5 minutes, which counts as traffic.
 *
 * Only the service built from main does this: free hours are shared by the whole Render account,
 * so staging is left to sleep. Set KEEP_AWAKE=false to turn it off. Elsewhere it does nothing.
 */
@Component
public class KeepAwake {

    private static final Logger log = LoggerFactory.getLogger(KeepAwake.class);

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    private final URI health;

    public KeepAwake(@Value("${app.keep-awake:true}") boolean enabled,
                     @Value("${RENDER_EXTERNAL_URL:}") String publicUrl,
                     @Value("${RENDER_GIT_BRANCH:}") String branch) {
        this.health = enabled && !publicUrl.isBlank() && "main".equals(branch)
                ? URI.create(publicUrl + "/api/health") : null;
        if (health != null) {
            log.info("keep_awake_on url={}", health);
        }
    }

    boolean active() {
        return health != null;
    }

    /** Sent in the background, so a slow answer never holds up the other scheduled jobs. */
    @Scheduled(fixedRate = 300_000, initialDelay = 60_000)
    public void ping() {
        if (health == null) {
            return;
        }
        HttpRequest request = HttpRequest.newBuilder(health).timeout(Duration.ofSeconds(60)).build();
        http.sendAsync(request, HttpResponse.BodyHandlers.discarding()).whenComplete((res, error) -> {
            if (error != null || res.statusCode() != 200) {
                log.warn("keep_awake_failed cause={}", error != null ? error.toString() : "status " + res.statusCode());
            }
        });
    }
}
