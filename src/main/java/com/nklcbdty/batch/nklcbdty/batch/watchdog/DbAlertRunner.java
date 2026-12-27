package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Lazy;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.DbProbe.Result;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * service 와 batch 의 DB 연결을 1분마다 보고 끊기면 메일을 보낸다.
 *
 * <p>2026-12-19 부터 CloudType 컨테이너 안에서만 DB 외부 포트가 막히는 일이 되풀이됐다. 자동으로
 * 재시작하지 않는 이유: CloudType API 키로는 목록 조회와 배포만 되고 중지·시작은 403 이다(12-24 확인).</p>
 *
 * <p>{@code @Scheduled} 를 쓰지 않는 이유: 이 앱의 스케줄러는 스레드가 하나라 링크검증(약 1시간) 동안 멈춘다.
 * {@code @Lazy(false)}: 이 앱은 lazy-initialization 이라 없으면 영영 안 뜬다.</p>
 *
 * <p>상태는 {@code /actuator/health/dbAlert} 에서 본다. 표준이 아닌 상태 이름을 써서
 * 전체 health 판정에는 영향을 주지 않는다.</p>
 */
@Slf4j
@Lazy(false)
@Component("dbAlertHealthIndicator")
class DbAlertRunner implements HealthIndicator {

    private final boolean enabled;
    private final List<DbAlert> alerts;
    private ScheduledExecutorService executor;

    DbAlertRunner(
        @Value("${watchdog.mail-to:}") String mailTo,
        @Value("${watchdog.service-url}") String serviceUrl,
        DataSource dataSource,
        JavaMailSender mailSender) {
        this.enabled = !mailTo.isBlank();
        DbAlert.Mailer mailer = (subject, text) -> {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setTo(mailTo.trim());
            message.setSubject(subject);
            message.setText(text);
            mailSender.send(message);
        };
        Clock clock = Clock.systemUTC();
        this.alerts = List.of(
            new DbAlert("nklcbdty-service", new ServiceDbProbe(serviceUrl), mailer, clock),
            new DbAlert("nklcbdty-batch", () -> checkOwn(dataSource), mailer, clock));
    }

    static Result checkOwn(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection()) {
            return connection.isValid(5) ? Result.UP : Result.DOWN;
        } catch (SQLException e) {
            return Result.DOWN;
        }
    }

    @PostConstruct
    void begin() {
        if (!enabled) {
            log.warn("[감시] watchdog.mail-to 가 비어 DB 끊김 알림을 끈다");
            return;
        }
        // 한쪽 점검이 시간 초과를 기다리는 동안 다른 쪽이 밀리지 않게 하나씩 맡긴다.
        executor = Executors.newScheduledThreadPool(alerts.size(), r -> {
            Thread thread = new Thread(r, "db-alert");
            thread.setDaemon(true);
            return thread;
        });
        alerts.forEach(a -> executor.scheduleWithFixedDelay(() -> tick(a), 1, 1, TimeUnit.MINUTES));
        log.info("[감시] DB 끊김 메일 알림 켜짐");
    }

    private void tick(DbAlert alert) {
        try {
            alert.tick();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            // 예외가 새면 ScheduledExecutor 가 다음 실행을 영영 멈춘다.
            log.error("[감시] {} 점검 중 오류", alert.name(), e);
        }
    }

    @PreDestroy
    void end() {
        if (executor != null) executor.shutdownNow();
    }

    @Override
    public Health health() {
        if (!enabled) return Health.status("DISABLED").build();
        Health.Builder body = Health.status("WATCHING");
        alerts.forEach(a -> body.withDetail(a.name(), a.describe()));
        return body.build();
    }
}
