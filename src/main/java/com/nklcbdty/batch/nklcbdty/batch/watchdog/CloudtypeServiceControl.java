package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.json.JSONException;
import org.json.JSONObject;

import lombok.extern.slf4j.Slf4j;

/**
 * CloudType API 로 서비스를 중지·시작한다. 경로는 공식 CLI(@cloudtype/cli 1.0.3)와 같다.
 *
 * <p>배포 설정을 통째로 덮어쓰는 배포 API 는 쓰지 않는다. 중지·시작은 본문이 없어서
 * 환경변수를 날릴 일이 없다.</p>
 */
@Slf4j
class CloudtypeServiceControl implements ServiceControl {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final URI versionUri;
    private final String deploymentUrl;
    private final String token;

    CloudtypeServiceControl(String serviceBaseUrl, String deploymentUrl, String token) {
        this.versionUri = URI.create(serviceBaseUrl + "/api/version");
        this.deploymentUrl = deploymentUrl;
        this.token = token;
    }

    @Override
    public Probe probe() throws InterruptedException {
        try {
            HttpResponse<String> res = http.send(
                HttpRequest.newBuilder(versionUri).timeout(Duration.ofSeconds(50)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            return res.statusCode() == 200 ? parse(res.body()) : Probe.NO_ANSWER;
        } catch (IOException e) {
            return Probe.NO_ANSWER;
        }
    }

    /** CloudType 은 5xx 를 HTML 로 바꾼다. db 상태가 분명히 적힌 JSON 만 믿는다. */
    static Probe parse(String body) {
        try {
            JSONObject db = new JSONObject(body).optJSONObject("db");
            String status = db == null ? "" : db.optString("status");
            if ("UP".equals(status)) return Probe.UP;
            if ("DOWN".equals(status)) return Probe.DB_DOWN;
        } catch (JSONException e) {
            // HTML 오류 페이지
        }
        return Probe.NO_ANSWER;
    }

    @Override
    public boolean stop() throws InterruptedException {
        return put("/stop");
    }

    @Override
    public boolean start() throws InterruptedException {
        return put("/start");
    }

    @Override
    public KeyCheck checkKey() throws InterruptedException {
        try {
            HttpResponse<String> res = send("/stat", "GET");
            if (accepted(res)) return KeyCheck.OK;
            log.warn("[감시] CloudType 키 확인 실패: HTTP {}", res.statusCode());
            return res.statusCode() == 401 || res.statusCode() == 403 ? KeyCheck.REJECTED : KeyCheck.UNKNOWN;
        } catch (IOException e) {
            log.warn("[감시] CloudType API 에 못 붙음: {}", e.toString());
            return KeyCheck.UNKNOWN;
        }
    }

    private boolean put(String action) throws InterruptedException {
        try {
            HttpResponse<String> res = send(action, "PUT");
            if (accepted(res)) return true;
            log.error("[감시] CloudType {} 거절: HTTP {}", action, res.statusCode());
        } catch (IOException e) {
            log.error("[감시] CloudType {} 요청 실패: {}", action, e.toString());
        }
        return false;
    }

    private HttpResponse<String> send(String action, String method) throws IOException, InterruptedException {
        return http.send(
            HttpRequest.newBuilder(URI.create(deploymentUrl + action))
                .timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bearer " + token)
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
    }

    /** CloudType 은 실패를 {"error":true} 로도 알린다. */
    private static boolean accepted(HttpResponse<String> res) {
        return res.statusCode() / 100 == 2 && !res.body().replace(" ", "").contains("\"error\":true");
    }
}
