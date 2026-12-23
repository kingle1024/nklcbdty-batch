package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.ServiceControl.KeyCheck;
import com.nklcbdty.batch.nklcbdty.batch.watchdog.ServiceControl.Probe;

import lombok.extern.slf4j.Slf4j;

/**
 * 서비스가 DB 에 못 붙으면 컨테이너를 새로 띄운다. {@link #tick()} 을 1분마다 부른다.
 *
 * <p>2026-12-19·21·22·23, CloudType 컨테이너 안에서만 DB 외부 포트가 막혀 로그인이 죽었다. 매번
 * 콘솔에서 중지했다가 시작하면 풀렸고, 새 컨테이너가 또 막힌 적도 있어(12-23) 몇 번 되풀이한다.</p>
 *
 * <p>DB 자체가 죽은 경우엔 재시작이 소용없으므로 {@link #QUICK_ATTEMPTS}번 뒤에는 1시간에 한 번만 한다.
 * 답이 아예 없는 것은 배포 중이거나 일부러 중지한 것일 수 있어, 우리가 재시작한 뒤가 아니면 건드리지 않는다.</p>
 */
@Slf4j
class ServiceWatchdog {

    static final int DOWN_THRESHOLD = 3;
    static final int QUICK_ATTEMPTS = 3;
    static final int START_TRIES = 5;
    /** 서비스 기동이 4분쯤 걸린다. */
    static final Duration GRACE = Duration.ofMinutes(8);
    static final Duration COOLDOWN = Duration.ofHours(1);
    /** 옛 컨테이너가 내려갈 시간. 콘솔에서 손으로 할 때와 같다. */
    static final Duration STOP_WAIT = Duration.ofSeconds(20);
    static final Duration START_RETRY_WAIT = Duration.ofSeconds(5);

    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final ServiceControl control;
    private final Clock clock;
    private final Sleeper sleeper;

    private int downCount;
    private volatile int attempts;
    private volatile Instant lastRestart;
    private Instant graceUntil = Instant.MIN;
    /** 우리가 중지했는데 아직 시작을 못 시켰다. 가장 위험한 상태라 매번 이것부터 처리한다. */
    private boolean startPending;
    private volatile KeyCheck key = KeyCheck.UNKNOWN;

    ServiceWatchdog(ServiceControl control, Clock clock, Sleeper sleeper) {
        this.control = control;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    void tick() throws InterruptedException {
        Probe probe = control.probe();
        if (startPending) {
            if (probe == Probe.NO_ANSWER) {
                startService();
                return;
            }
            // 답을 한다 = 중지되지 않았다(키가 거절됐을 때 등). 평소 점검으로 돌아간다.
            startPending = false;
        }
        if (key != KeyCheck.OK) key = control.checkKey();

        if (probe == Probe.UP) {
            if (attempts > 0) log.info("[감시] 서비스 DB 연결 복구됨 (재시작 {}번)", attempts);
            attempts = 0;
            downCount = 0;
            return;
        }
        Instant now = clock.instant();
        if (now.isBefore(graceUntil)) return;
        if (probe == Probe.NO_ANSWER && attempts == 0) return;

        downCount++;
        log.warn("[감시] 서비스 이상 {} ({}/{})", probe, downCount, DOWN_THRESHOLD);
        if (downCount < DOWN_THRESHOLD) return;
        if (attempts >= QUICK_ATTEMPTS && now.isBefore(lastRestart.plus(COOLDOWN))) return;
        restart(now);
    }

    private void restart(Instant now) throws InterruptedException {
        attempts++;
        lastRestart = now;
        downCount = 0;
        log.error("[감시] 서비스가 DB 에 못 붙어 재시작한다 ({}번째)", attempts);
        // 요청이 전달됐는데 응답만 못 받았을 수도 있다. 이미 떠 있으면 시작은 아무 일도 안 하므로
        // 중지가 실패로 보여도 시작은 꼭 보낸다.
        startPending = true;
        boolean interrupted = false;
        try {
            if (control.stop()) sleeper.sleep(STOP_WAIT);
        } catch (InterruptedException e) {
            // batch 가 내려가는 중이다. 서비스를 중지된 채로 두고 갈 수는 없다.
            interrupted = true;
        }
        startService();
        if (interrupted) Thread.currentThread().interrupt();
    }

    private void startService() throws InterruptedException {
        for (int i = 1; i <= START_TRIES; i++) {
            if (control.start()) {
                startPending = false;
                graceUntil = clock.instant().plus(GRACE);
                log.info("[감시] 서비스 시작 요청 완료");
                return;
            }
            if (i < START_TRIES) sleeper.sleep(START_RETRY_WAIT);
        }
        log.error("[감시] 서비스 시작 요청이 {}번 실패했다. 다음 점검에서 다시 시도한다", START_TRIES);
    }

    KeyCheck key() {
        return key;
    }

    int attempts() {
        return attempts;
    }

    Instant lastRestart() {
        return lastRestart;
    }
}
