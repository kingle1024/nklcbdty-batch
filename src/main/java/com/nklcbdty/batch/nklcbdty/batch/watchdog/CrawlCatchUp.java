package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.function.BooleanSupplier;

import org.springframework.batch.core.BatchStatus;

import lombok.extern.slf4j.Slf4j;

/**
 * 07시 수집을 놓친 날, DB 가 돌아오면 수집만 한 번 돌린다. {@link #tick()} 을 1분마다 부른다.
 *
 * <p>하루 한 번은 메모리가 아니라 배치 실행 기록으로 지킨다. DB 가 끊기면 앱을 재시작해야 풀리므로
 * 메모리에 적어 둔 것은 정작 필요할 때 사라진다.</p>
 */
@Slf4j
class CrawlCatchUp {

    static final ZoneId KST = ZoneId.of("Asia/Seoul");
    /** CrawlerBatchScheduler 의 예약 시각. */
    static final LocalTime SCHEDULED = LocalTime.of(7, 0);
    /** 예약 실행이 기록을 남길 시간을 준 뒤부터, 자정을 넘기지 않을 때까지만 시작한다. */
    static final LocalTime FROM = LocalTime.of(7, 10);
    static final LocalTime UNTIL = LocalTime.of(22, 30);
    static final int STABLE = 3;

    /** 수집 실행 기록 한 건. {@code catchUpDate} 는 보충 실행일 때만 있다. */
    record Run(Instant created, BatchStatus status, String catchUpDate) { }

    interface Crawls {
        /** 최근 실행 기록. */
        List<Run> recent();

        /** 끝날 때까지 돌리고 결과를 돌려준다. */
        BatchStatus run(String catchUpDate) throws Exception;
    }

    private final BooleanSupplier dbsUp;
    private final Crawls crawls;
    private final Clock clock;
    private final Instant bootedAt;

    private int ups;
    private LocalDate settled;
    private volatile String state = "대기";

    CrawlCatchUp(BooleanSupplier dbsUp, Crawls crawls, Clock clock) {
        this.dbsUp = dbsUp;
        this.crawls = crawls;
        this.clock = clock;
        this.bootedAt = clock.instant();
    }

    void tick() throws Exception {
        ZonedDateTime now = clock.instant().atZone(KST);
        LocalDate today = now.toLocalDate();
        LocalTime time = now.toLocalTime();
        if (today.equals(settled)) return;
        if (time.isBefore(FROM) || !time.isBefore(UNTIL)) {
            ups = 0;
            state = "대기";
            return;
        }
        // 수집은 service 가 하고 기록은 batch 가 하므로 둘 다 붙어 있어야 한다.
        if (!dbsUp.getAsBoolean()) {
            ups = 0;
            state = "DB 연결 기다림";
            return;
        }
        if (++ups < STABLE) return;

        Instant scheduled = today.atTime(SCHEDULED).atZone(KST).toInstant();
        List<Run> runs = crawls.recent().stream().filter(r -> !r.created().isBefore(scheduled)).toList();
        if (runs.stream().anyMatch(r -> today.toString().equals(r.catchUpDate()))) {
            settle(today, "보충 이미 실행함");
        } else if (runs.stream().anyMatch(r -> r.status() == BatchStatus.COMPLETED)) {
            settle(today, "수집됨");
        } else if (runs.stream().anyMatch(r -> r.status().isRunning() && !r.created().isBefore(bootedAt))) {
            // 이 앱이 뜨기 전에 시작한 '실행 중' 은 재시작으로 죽은 기록이라 세지 않는다.
            state = "수집 실행 중";
        } else {
            catchUp(today);
        }
    }

    private void catchUp(LocalDate today) throws Exception {
        log.warn("[보충] {} 07시 수집 기록이 없어 지금 한 번 돌린다", today);
        state = "보충 실행 중";
        // 기록을 남기기 전에 실패하면 예외가 나고, 그때는 한 번을 쓴 것이 아니라 다시 시도한다.
        ups = 0;
        BatchStatus result;
        try {
            result = crawls.run(today.toString());
        } catch (Exception e) {
            state = "보충 시작 실패, 다시 시도";
            throw e;
        }
        log.info("[보충] 수집 끝: {}", result);
        settle(today, "보충 " + result);
    }

    private void settle(LocalDate today, String how) {
        settled = today;
        state = today + " " + how;
    }

    String describe() {
        return state;
    }
}
