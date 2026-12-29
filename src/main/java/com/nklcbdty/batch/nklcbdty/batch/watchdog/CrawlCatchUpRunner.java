package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.DbProbe.Result;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * {@link CrawlCatchUp} 을 1분마다 돌린다. 메일 배치는 부르지 않는다.
 *
 * <p>전용 스레드를 쓰는 이유: 수집은 20분 넘게 걸려서, 하나뿐인 {@code @Scheduled} 스레드나 DB 알림
 * 스레드에 얹으면 그동안 다른 예약이 멈춘다. 상태는 {@code /actuator/health/crawlCatchUp} 에서 본다.</p>
 */
@Slf4j
@Lazy(false)
@Component("crawlCatchUpHealthIndicator")
class CrawlCatchUpRunner implements HealthIndicator {

    static final String CATCH_UP = "catchUp";
    private static final String JOB_NAME = "crawlerBatchJob";

    private final boolean enabled;
    final BatchCrawls crawls;
    private final CrawlCatchUp catchUp;
    private ScheduledExecutorService executor;

    // 배치 빈은 ObjectProvider 로 받는다. 바로 주입하면 DB 가 끊긴 채 뜰 때 기동하면서 만들어진다.
    CrawlCatchUpRunner(
        @Value("${crawler.catch-up-enabled:true}") boolean enabled,
        @Value("${watchdog.service-url}") String serviceUrl,
        DataSource dataSource,
        ObjectProvider<JobExplorer> explorer,
        ObjectProvider<JobLauncher> launcher,
        @Qualifier(JOB_NAME) ObjectProvider<Job> crawlerJob) {
        this.enabled = enabled;
        ServiceDbProbe service = new ServiceDbProbe(serviceUrl);
        this.crawls = new BatchCrawls(explorer, launcher, crawlerJob);
        this.catchUp = new CrawlCatchUp(
            () -> DbAlertRunner.checkOwn(dataSource) == Result.UP && serviceUp(service),
            crawls,
            Clock.systemUTC());
    }

    private static boolean serviceUp(ServiceDbProbe service) {
        try {
            return service.check() == Result.UP;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 스프링 배치 실행 기록을 읽고 수집 잡을 돌린다. */
    record BatchCrawls(ObjectProvider<JobExplorer> explorer, ObjectProvider<JobLauncher> launcher,
                       ObjectProvider<Job> job) implements CrawlCatchUp.Crawls {

        @Override
        public List<CrawlCatchUp.Run> recent() {
            JobExplorer jobs = explorer.getObject();
            return jobs.getJobInstances(JOB_NAME, 0, 20).stream()
                .flatMap(i -> jobs.getJobExecutions(i).stream())
                .map(BatchCrawls::toRun)
                .toList();
        }

        private static CrawlCatchUp.Run toRun(JobExecution e) {
            // 배치는 JVM 기본 시간대의 LocalDateTime 으로 적는다.
            return new CrawlCatchUp.Run(e.getCreateTime().atZone(ZoneId.systemDefault()).toInstant(),
                e.getStatus(), e.getJobParameters().getString(CATCH_UP));
        }

        @Override
        public BatchStatus run(String catchUpDate) throws Exception {
            // 날짜만 파라미터로 넣어 하루에 인스턴스가 하나만 생기게 한다.
            return launcher.getObject().run(job.getObject(),
                new JobParametersBuilder().addString(CATCH_UP, catchUpDate).toJobParameters()).getStatus();
        }
    }

    @PostConstruct
    void begin() {
        if (!enabled) return;
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "crawl-catch-up");
            thread.setDaemon(true);
            return thread;
        });
        executor.scheduleWithFixedDelay(this::tick, 1, 1, TimeUnit.MINUTES);
        log.info("[보충] 놓친 수집 보충 켜짐");
    }

    private void tick() {
        try {
            catchUp.tick();
        } catch (Exception e) {
            // 예외가 새면 ScheduledExecutor 가 다음 실행을 영영 멈춘다.
            log.error("[보충] 놓친 수집 확인 중 오류, 다음 점검에서 다시 본다", e);
        }
    }

    @PreDestroy
    void end() {
        if (executor != null) executor.shutdownNow();
    }

    @Override
    public Health health() {
        if (!enabled) return Health.status("DISABLED").build();
        return Health.status("WATCHING").withDetail("state", catchUp.describe()).build();
    }
}
