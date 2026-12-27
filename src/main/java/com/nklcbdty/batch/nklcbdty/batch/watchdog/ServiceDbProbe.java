package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.json.JSONException;
import org.json.JSONObject;

/** nklcbdty-service 의 {@code /api/version} 에 적힌 db 상태를 읽는다. */
class ServiceDbProbe implements DbProbe {

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final URI versionUri;

    ServiceDbProbe(String serviceBaseUrl) {
        this.versionUri = URI.create(serviceBaseUrl + "/api/version");
    }

    @Override
    public Result check() throws InterruptedException {
        try {
            HttpResponse<String> res = http.send(
                HttpRequest.newBuilder(versionUri).timeout(Duration.ofSeconds(50)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            return res.statusCode() == 200 ? parse(res.body()) : Result.UNKNOWN;
        } catch (IOException e) {
            return Result.UNKNOWN;
        }
    }

    /** CloudType 은 5xx 를 HTML 로 바꾼다. db 상태가 분명히 적힌 JSON 만 믿는다. */
    static Result parse(String body) {
        try {
            JSONObject db = new JSONObject(body).optJSONObject("db");
            String status = db == null ? "" : db.optString("status");
            if ("UP".equals(status)) return Result.UP;
            if ("DOWN".equals(status)) return Result.DOWN;
        } catch (JSONException e) {
            // HTML 오류 페이지
        }
        return Result.UNKNOWN;
    }
}
