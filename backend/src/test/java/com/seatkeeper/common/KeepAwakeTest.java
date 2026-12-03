package com.seatkeeper.common;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

/** Production keeps itself awake through its public address; staging and local runs do nothing. */
class KeepAwakeTest {

    @Test
    void onlyTheProductionServicePingsItself() throws Exception {
        assertThat(new KeepAwake(true, "", "").active()).isFalse();                                  // local
        assertThat(new KeepAwake(true, "https://x.example", "gates/hardening").active()).isFalse();  // staging
        assertThat(new KeepAwake(false, "https://x.example", "main").active()).isFalse();            // turned off

        CountDownLatch asked = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/health", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            asked.countDown();
        });
        server.start();
        try {
            new KeepAwake(true, "http://127.0.0.1:" + server.getAddress().getPort(), "main").ping();
            assertThat(asked.await(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            server.stop(0);
        }
    }
}
