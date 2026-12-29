package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.CrawlCatchUp.Run;

class CrawlCatchUpTest {

    private Instant now = at("2026-12-28T04:01");
    private boolean up = true;
    private int probes;
    private RuntimeException launchError;
    private BatchStatus result = BatchStatus.COMPLETED;
    private final List<Run> runs = new ArrayList<>();
    private final List<String> launched = new ArrayList<>();
    private CrawlCatchUp catchUp = boot();

    private static Instant at(String kst) {
        return LocalDateTime.parse(kst).atZone(CrawlCatchUp.KST).toInstant();
    }

    private CrawlCatchUp boot() {
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        return new CrawlCatchUp(() -> { probes++; return up; }, new CrawlCatchUp.Crawls() {
            @Override public List<Run> recent() { return List.copyOf(runs); }
            @Override public BatchStatus run(String date) {
                if (launchError != null) throw launchError;
                launched.add(date);
                runs.add(new Run(now, result, date));
                return result;
            }
        }, clock);
    }

    private void ticksFrom(String kst, int minutes) throws Exception {
        now = at(kst);
        for (int i = 0; i < minutes; i++, now = now.plusSeconds(60)) catchUp.tick();
    }

    @Test
    @DisplayName("놓친 날 DB 가 3번 연속 붙으면 한 번만 돌린다")
    void runsOnceAfterRecovery() throws Exception {
        up = false;
        ticksFrom("2026-12-28T07:00", 60);
        assertThat(launched).isEmpty();
        up = true;
        ticksFrom("2026-12-28T14:00", 2);
        assertThat(launched).isEmpty();
        ticksFrom("2026-12-28T14:02", 60);
        assertThat(launched).containsExactly("2026-12-28");
    }

    @Test
    @DisplayName("붙었다 끊겼다 하면 기다린다")
    void waitsWhileFlapping() throws Exception {
        for (int i = 0; i < 10; i++) {
            up = i % 3 != 2;
            ticksFrom("2026-12-28T14:0" + i, 1);
        }
        assertThat(launched).isEmpty();
    }

    @Test
    @DisplayName("보충이 실패로 끝났어도, 재시작한 뒤에도 그날은 다시 돌리지 않는다")
    void onceADayAcrossRestart() throws Exception {
        result = BatchStatus.FAILED;
        ticksFrom("2026-12-28T14:00", 5);
        now = at("2026-12-28T15:00");
        catchUp = boot();
        ticksFrom("2026-12-28T15:01", 30);
        assertThat(launched).hasSize(1);
    }

    @Test
    @DisplayName("오늘 수집이 끝나 있으면 돌리지 않고 더 묻지도 않는다")
    void skipsWhenAlreadyCrawled() throws Exception {
        runs.add(new Run(at("2026-12-28T07:00"), BatchStatus.COMPLETED, null));
        ticksFrom("2026-12-28T07:10", 60);
        assertThat(launched).isEmpty();
        assertThat(probes).isEqualTo(CrawlCatchUp.STABLE);
    }

    @Test
    @DisplayName("어제 수집은 오늘 것으로 치지 않고, 실패한 07시 수집은 보충한다")
    void yesterdayOrFailedDoesNotCount() throws Exception {
        runs.add(new Run(at("2026-12-27T17:04"), BatchStatus.COMPLETED, null));
        runs.add(new Run(at("2026-12-28T07:00"), BatchStatus.FAILED, null));
        ticksFrom("2026-12-28T08:30", 5);
        assertThat(launched).hasSize(1);
    }

    @Test
    @DisplayName("도는 중이면 기다리고, 재시작으로 죽은 '실행 중' 기록은 무시한다")
    void runningVersusOrphaned() throws Exception {
        runs.add(new Run(at("2026-12-28T07:00"), BatchStatus.STARTED, null));
        ticksFrom("2026-12-28T07:10", 20);
        assertThat(launched).isEmpty();
        catchUp = boot();
        ticksFrom("2026-12-28T07:31", 5);
        assertThat(launched).hasSize(1);
    }

    @Test
    @DisplayName("07:10 전과 22:30 뒤에는 시작하지 않는다")
    void onlyInsideWindow() throws Exception {
        ticksFrom("2026-12-28T06:00", 70);
        ticksFrom("2026-12-28T22:30", 90);
        assertThat(launched).isEmpty();
        assertThat(probes).isZero();
    }

    @Test
    @DisplayName("기록을 남기기 전에 실패하면 다시 시도한다")
    void retriesWhenLaunchFails() throws Exception {
        launchError = new IllegalStateException("Connect timed out");
        assertThatThrownBy(() -> ticksFrom("2026-12-28T14:00", 3)).hasMessage("Connect timed out");
        launchError = null;
        ticksFrom("2026-12-28T14:03", 3);
        assertThat(launched).hasSize(1);
    }

    @Test
    @DisplayName("다음 날은 다시 본다")
    void nextDay() throws Exception {
        ticksFrom("2026-12-28T14:00", 5);
        ticksFrom("2026-12-29T14:00", 5);
        assertThat(launched).containsExactly("2026-12-28", "2026-12-29");
    }
}
