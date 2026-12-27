package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.DbProbe.Result;
import com.sun.net.httpserver.HttpServer;

class ServiceDbProbeTest {

    private volatile int status = 200;
    private volatile String body;

    @Test
    @DisplayName("db 상태가 적힌 200 응답만 믿는다")
    void trustsOnlyExplicitStatus() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/version", ex -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        ServiceDbProbe probe = new ServiceDbProbe("http://127.0.0.1:" + server.getAddress().getPort());
        try {
            body = "{\"redis\":{\"status\":\"DOWN\"},\"db\":{\"status\":\"UP\",\"ms\":3}}";
            assertThat(probe.check()).isEqualTo(Result.UP);
            body = "{\"redis\":{\"status\":\"UP\"},\"db\":{\"status\":\"DOWN\",\"ms\":10000}}";
            assertThat(probe.check()).isEqualTo(Result.DOWN);
            status = 503;
            assertThat(probe.check()).isEqualTo(Result.UNKNOWN);
            status = 200;
            body = "<!DOCTYPE html><html></html>";
            assertThat(probe.check()).isEqualTo(Result.UNKNOWN);
            body = "{\"version\":\"1\"}";
            assertThat(probe.check()).isEqualTo(Result.UNKNOWN);
        } finally {
            server.stop(0);
        }
        assertThat(probe.check()).isEqualTo(Result.UNKNOWN);
    }
}
