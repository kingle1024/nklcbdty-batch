package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.ServiceControl.KeyCheck;
import com.nklcbdty.batch.nklcbdty.batch.watchdog.ServiceControl.Probe;
import com.sun.net.httpserver.HttpServer;

class CloudtypeServiceControlTest {

    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String body = "{}";
    private HttpServer server;
    private CloudtypeServiceControl control;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            requests.add(ex.getRequestMethod() + " " + ex.getRequestURI() + " "
                + ex.getRequestHeaders().getFirst("Authorization"));
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
        String base = "http://127.0.0.1:" + server.getAddress().getPort();
        control = new CloudtypeServiceControl(base, base + "/d/app", "k");
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    @DisplayName("중지·시작은 본문 없는 PUT 이고, 감시 조회에는 키를 싣지 않는다")
    void sendsExpectedRequests() throws Exception {
        assertThat(control.stop()).isTrue();
        assertThat(control.start()).isTrue();
        control.probe();
        assertThat(requests).containsExactly(
            "PUT /d/app/stop Bearer k", "PUT /d/app/start Bearer k", "GET /api/version null");
    }

    @Test
    @DisplayName("거절은 상태 코드로도 본문으로도 알아본다")
    void recognisesRejection() throws Exception {
        body = "{\"error\": true,\"message\":\"permission denied\"}";
        assertThat(control.stop()).isFalse();
        status = 403;
        assertThat(control.start()).isFalse();
        assertThat(control.checkKey()).isEqualTo(KeyCheck.REJECTED);
    }

    @Test
    @DisplayName("db 상태가 적힌 응답만 믿는다")
    void parsesVersionBody() throws Exception {
        assertThat(CloudtypeServiceControl.parse("{\"redis\":{\"status\":\"DOWN\"},\"db\":{\"status\":\"UP\",\"ms\":3}}")).isEqualTo(Probe.UP);
        assertThat(CloudtypeServiceControl.parse("{\"redis\":{\"status\":\"UP\"},\"db\":{\"status\":\"DOWN\",\"ms\":0}}")).isEqualTo(Probe.DB_DOWN);
        assertThat(CloudtypeServiceControl.parse("<!DOCTYPE html><html></html>")).isEqualTo(Probe.NO_ANSWER);
        assertThat(CloudtypeServiceControl.parse("{\"version\":\"1\"}")).isEqualTo(Probe.NO_ANSWER);
        status = 503;
        body = "{\"db\":{\"status\":\"DOWN\"}}";
        assertThat(control.probe()).isEqualTo(Probe.NO_ANSWER);
        server.stop(0);
        assertThat(control.probe()).isEqualTo(Probe.NO_ANSWER);
        assertThat(control.stop()).isFalse();
    }
}
