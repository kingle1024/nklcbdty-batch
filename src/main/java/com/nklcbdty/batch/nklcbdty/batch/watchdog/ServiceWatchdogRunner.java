package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.time.Clock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.ServiceControl.KeyCheck;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * 감시를 1분마다 돌린다. 환경변수 {@code CLOUDTYPE_TOKEN} 이 없으면 아무것도 하지 않는다.
 *
 * <p>{@code @Scheduled} 를 쓰지 않는 이유: 이 앱의 스케줄러는 스레드가 하나라 링크검증(약 1시간) 동안 멈춘다.
 * {@code @Lazy(false)}: 이 앱은 lazy-initialization 이라 없으면 영영 안 뜬다.</p>
 *
 * <p>상태는 {@code /actuator/health/serviceWatchdog} 에서 본다. 표준이 아닌 상태 이름을 써서
 * 전체 health 판정에는 영향을 주지 않는다.</p>
 */
@Slf4j
@Lazy(false)
@Component("serviceWatchdogHealthIndicator")
class ServiceWatchdogRunner implements HealthIndicator {

    private final String token;
    private final ServiceWatchdog watchdog;
    private ScheduledExecutorService executor;

    ServiceWatchdogRunner(
        @Value("${watchdog.cloudtype-token:}") String token,
        @Value("${watchdog.service-url}") String serviceUrl,
        @Value("${watchdog.deployment-url}") String deploymentUrl) {
        this.token = token.trim();
        this.watchdog = new ServiceWatchdog(
            new CloudtypeServiceControl(serviceUrl, deploymentUrl, this.token),
            Clock.systemUTC(),
            d -> Thread.sleep(d.toMillis()));
    }

    @PostConstruct
    void begin() {
        if (!enabled()) {
            log.warn("[감시] CLOUDTYPE_TOKEN 이 {} 서비스 자동 재시작을 끈다", token.isEmpty() ? "없어" : "키 모양이 아니라");
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "service-watchdog"));
        executor.scheduleWithFixedDelay(this::tick, 1, 1, TimeUnit.MINUTES);
        log.info("[감시] 서비스 자동 재시작 켜짐");
    }

    private void tick() {
        try {
            watchdog.tick();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            // 예외가 새면 ScheduledExecutor 가 다음 실행을 영영 멈춘다.
            log.error("[감시] 점검 중 오류", e);
        }
    }

    /** 중지와 시작 사이에 batch 가 내려가면 시작 요청까지 보내고 끝낸다. */
    @PreDestroy
    void end() throws InterruptedException {
        if (executor == null) return;
        executor.shutdownNow();
        executor.awaitTermination(25, TimeUnit.SECONDS);
    }

    @Override
    public Health health() {
        if (token.isEmpty()) return Health.status("DISABLED").build();
        if (!enabled()) return Health.status("KEY_MALFORMED").build();
        KeyCheck key = watchdog.key();
        Health.Builder body = Health.status(key == KeyCheck.OK ? "WATCHING" : "KEY_" + key)
            .withDetail("attempts", watchdog.attempts());
        if (watchdog.lastRestart() != null) body.withDetail("lastRestart", watchdog.lastRestart().toString());
        return body.build();
    }

    /** 토큰 자리에 한글 안내문이 들어가 있던 적이 있다. 그러면 HTTP 헤더로 못 보낸다. */
    private boolean enabled() {
        return token.matches("[!-~]+");
    }
}
