package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.ServiceControl.KeyCheck;
import com.nklcbdty.batch.nklcbdty.batch.watchdog.ServiceControl.Probe;

class ServiceWatchdogTest {

    private Instant now = Instant.parse("2026-12-23T00:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final Fake control = new Fake();
    private boolean interruptSleep;
    private final ServiceWatchdog watchdog = new ServiceWatchdog(control, clock, d -> {
        if (interruptSleep) throw new InterruptedException();
        now = now.plus(d);
    });

    private void minutes(int count) throws InterruptedException {
        for (int i = 0; i < count; i++) {
            watchdog.tick();
            now = now.plus(Duration.ofMinutes(1));
        }
    }

    @Test
    @DisplayName("DB 가 세 번 연속 막혀 있으면 중지했다가 시작한다")
    void restartsAfterThreeDowns() throws Exception {
        control.probe = Probe.DB_DOWN;
        minutes(2);
        assertThat(control.calls).isEmpty();
        minutes(1);
        assertThat(control.calls).containsExactly("stop", "start");
    }

    @Test
    @DisplayName("잠깐 끊겼다 붙으면 재시작하지 않는다")
    void blipIsIgnored() throws Exception {
        for (int i = 0; i < 5; i++) {
            control.probe = Probe.DB_DOWN;
            minutes(2);
            control.probe = Probe.UP;
            minutes(1);
        }
        assertThat(control.calls).isEmpty();
    }

    @Test
    @DisplayName("답이 없는 것만으로는 건드리지 않는다 — 배포 중이거나 일부러 중지했을 수 있다")
    void silenceAloneDoesNothing() throws Exception {
        control.probe = Probe.NO_ANSWER;
        minutes(120);
        assertThat(control.calls).isEmpty();
    }

    @Test
    @DisplayName("재시작 뒤 기동 시간 동안은 기다리고, 새 컨테이너도 막혀 있으면 다시 재시작한다")
    void retriesWhenNewContainerIsBlockedToo() throws Exception {
        control.probe = Probe.DB_DOWN;
        minutes(3);
        control.probe = Probe.NO_ANSWER;
        minutes(4);
        control.probe = Probe.DB_DOWN;
        minutes(3);
        assertThat(control.calls).hasSize(2);
        minutes(5);
        assertThat(control.calls).containsExactly("stop", "start", "stop", "start");
        control.probe = Probe.UP;
        minutes(1);
        assertThat(watchdog.attempts()).isZero();
    }

    @Test
    @DisplayName("DB 자체가 죽었으면 세 번 뒤에는 1시간에 한 번만 재시작한다")
    void slowsDownWhenRestartDoesNotHelp() throws Exception {
        control.probe = Probe.DB_DOWN;
        minutes(60);
        assertThat(control.calls.stream().filter("stop"::equals)).hasSize(3);
        minutes(180);
        assertThat(control.calls.stream().filter("stop"::equals).count()).isBetween(5L, 6L);
    }

    @Test
    @DisplayName("중지한 뒤 시작이 계속 실패하면 다음 점검에서 시작부터 다시 보낸다")
    void neverLeavesServiceStopped() throws Exception {
        control.probe = Probe.DB_DOWN;
        control.startOk = false;
        minutes(3);
        control.probe = Probe.NO_ANSWER;
        control.calls.clear();
        control.startOk = true;
        minutes(1);
        assertThat(control.calls).containsExactly("start");
    }

    @Test
    @DisplayName("키가 거절돼 중지되지 않았으면 평소 점검으로 돌아간다")
    void rejectedKeyDoesNotGetStuck() throws Exception {
        control.probe = Probe.DB_DOWN;
        control.startOk = false;
        control.stopOk = false;
        minutes(3);
        control.probe = Probe.UP;
        control.calls.clear();
        minutes(5);
        assertThat(control.calls).isEmpty();
        assertThat(watchdog.attempts()).isZero();
    }

    @Test
    @DisplayName("중지와 시작 사이에 batch 가 내려가도 시작은 보낸다")
    void interruptedBetweenStopAndStart() throws Exception {
        control.probe = Probe.DB_DOWN;
        interruptSleep = true;
        minutes(3);
        assertThat(control.calls).containsExactly("stop", "start");
        assertThat(Thread.interrupted()).isTrue();
    }

    private static class Fake implements ServiceControl {
        Probe probe = Probe.UP;
        boolean stopOk = true;
        boolean startOk = true;
        final List<String> calls = new ArrayList<>();

        @Override public Probe probe() { return probe; }
        @Override public boolean stop() { calls.add("stop"); return stopOk; }
        @Override public boolean start() { calls.add("start"); return startOk; }
        @Override public KeyCheck checkKey() { return KeyCheck.OK; }
    }
}
