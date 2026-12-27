package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.DbProbe.Result;

import lombok.extern.slf4j.Slf4j;

/**
 * 감시 대상 하나의 DB 연결이 끊기면 메일을 보낸다. {@link #tick()} 을 1분마다 부른다.
 *
 * <p>끊김이 {@link #THRESHOLD}번 연속이면 한 통, 계속 끊겨 있으면 {@link #REMIND}마다 한 통,
 * 다시 붙으면 한 통. 발송에 실패하면 보낸 것으로 치지 않고 다음 점검에서 다시 보낸다.</p>
 *
 * <p>답이 없는 것({@link Result#UNKNOWN})은 배포 중이거나 일부러 중지한 것일 수 있어 세지 않는다.</p>
 */
@Slf4j
class DbAlert {

    static final int THRESHOLD = 3;
    static final Duration REMIND = Duration.ofHours(6);
    private static final DateTimeFormatter KST =
        DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.of("Asia/Seoul"));

    interface Mailer {
        void send(String subject, String text);
    }

    private final String name;
    private final DbProbe probe;
    private final Mailer mailer;
    private final Clock clock;

    private int downs;
    private int ups;
    private Instant firstDown;
    private Instant lastMail;
    private volatile Result last = Result.UNKNOWN;
    /** 끊김 메일을 보냈고 아직 복구 메일을 안 보냈다. */
    private volatile boolean alerted;
    private volatile boolean mailFailed;

    DbAlert(String name, DbProbe probe, Mailer mailer, Clock clock) {
        this.name = name;
        this.probe = probe;
        this.mailer = mailer;
        this.clock = clock;
    }

    void tick() throws InterruptedException {
        last = probe.check();
        Instant now = clock.instant();
        switch (last) {
            case DOWN -> {
                ups = 0;
                if (++downs == 1 && !alerted) firstDown = now;
                log.warn("[감시] {} DB 연결 끊김 ({}번째)", name, downs);
                if (alerted ? !now.isBefore(lastMail.plus(REMIND)) : downs >= THRESHOLD) sendDown(now);
            }
            case UP -> {
                downs = 0;
                // 붙었다 끊겼다 할 때 메일이 쏟아지지 않게 복구도 연속으로 확인한다.
                if (alerted && ++ups >= THRESHOLD) sendRecovered(now);
            }
            default -> { }
        }
    }

    private void sendDown(Instant now) {
        String subject = "[nklcbdty] " + name + " DB 연결 끊김" + (alerted ? " (계속)" : "");
        String text = name + " 이(가) DB 에 붙지 못하고 있습니다.\n\n"
            + "처음 확인: " + KST.format(firstDown) + "\n"
            + "마지막 확인: " + KST.format(now) + "\n\n"
            + "CloudType 콘솔에서 " + name + " 을(를) 중지하고 20초쯤 뒤 시작하세요.\n"
            + "한 번에 안 풀리면 몇 번 되풀이합니다. 자동으로 재시작하지는 않습니다.\n"
            + "https://app.cloudtype.io\n\n"
            + "계속 끊겨 있으면 " + REMIND.toHours() + "시간마다, 다시 붙으면 한 번 더 메일을 보냅니다.\n";
        if (!send(subject, text)) return;
        alerted = true;
        lastMail = now;
    }

    private void sendRecovered(Instant now) {
        if (!send("[nklcbdty] " + name + " DB 연결 복구",
            name + " 이(가) 다시 DB 에 붙었습니다.\n\n"
                + "끊김: " + KST.format(firstDown) + "\n"
                + "복구 확인: " + KST.format(now) + "\n")) return;
        alerted = false;
        ups = 0;
    }

    private boolean send(String subject, String text) {
        try {
            mailer.send(subject, text);
            mailFailed = false;
            log.info("[감시] 메일 보냄: {}", subject);
            return true;
        } catch (RuntimeException e) {
            mailFailed = true;
            log.error("[감시] 메일 발송 실패, 다음 점검에서 다시 보낸다: {}", subject, e);
            return false;
        }
    }

    String name() {
        return name;
    }

    /** health 에 싣는 한 줄. */
    String describe() {
        return last + (alerted ? ", 끊김 메일 보냄" : "") + (mailFailed ? ", 메일 발송 실패" : "");
    }
}
