package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.DbProbe.Result;

class DbAlertTest {

    private static final String DOWN = "[nklcbdty] app DB 연결 끊김";
    private static final String STILL = DOWN + " (계속)";
    private static final String BACK = "[nklcbdty] app DB 연결 복구";

    private Instant now = Instant.parse("2026-12-27T00:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final List<String> subjects = new ArrayList<>();
    private final List<String> texts = new ArrayList<>();
    private Result result = Result.UP;
    private boolean mailBroken;
    private final DbAlert alert = new DbAlert("app", () -> result, (subject, text) -> {
        if (mailBroken) throw new IllegalStateException("smtp");
        subjects.add(subject);
        texts.add(text);
    }, clock);

    private void minutes(Result r, int count) throws InterruptedException {
        result = r;
        for (int i = 0; i < count; i++) {
            alert.tick();
            now = now.plus(Duration.ofMinutes(1));
        }
    }

    @Test
    @DisplayName("세 번 연속 끊기면 한 통만 보내고, 시각은 한국 시간으로 적는다")
    void mailsOnceAfterThreeDowns() throws Exception {
        minutes(Result.DOWN, 2);
        assertThat(subjects).isEmpty();
        minutes(Result.DOWN, 60);
        assertThat(subjects).containsExactly(DOWN);
        assertThat(texts.get(0)).contains("처음 확인: 12-27 09:00", "마지막 확인: 12-27 09:02");
    }

    @Test
    @DisplayName("잠깐 끊겼다 붙으면 보내지 않는다")
    void blipIsIgnored() throws Exception {
        for (int i = 0; i < 5; i++) {
            minutes(Result.DOWN, 2);
            minutes(Result.UP, 1);
        }
        assertThat(subjects).isEmpty();
    }

    @Test
    @DisplayName("답이 없는 것만으로는 보내지 않지만, 끊김 사이에 끼어도 세던 것은 이어진다")
    void unknownIsNeutral() throws Exception {
        minutes(Result.UNKNOWN, 120);
        assertThat(subjects).isEmpty();
        minutes(Result.DOWN, 2);
        minutes(Result.UNKNOWN, 1);
        minutes(Result.DOWN, 1);
        assertThat(subjects).containsExactly(DOWN);
    }

    @Test
    @DisplayName("계속 끊겨 있으면 6시간마다 다시 보낸다")
    void reminds() throws Exception {
        minutes(Result.DOWN, 13 * 60);
        assertThat(subjects).containsExactly(DOWN, STILL, STILL);
    }

    @Test
    @DisplayName("세 번 연속 붙으면 복구를 한 번 알리고, 다시 끊기면 새로 알린다")
    void recovers() throws Exception {
        minutes(Result.DOWN, 3);
        minutes(Result.UP, 2);
        assertThat(subjects).containsExactly(DOWN);
        minutes(Result.UP, 10);
        assertThat(subjects).containsExactly(DOWN, BACK);
        minutes(Result.DOWN, 3);
        assertThat(subjects).containsExactly(DOWN, BACK, DOWN);
    }

    @Test
    @DisplayName("붙었다 끊겼다 해도 메일이 쏟아지지 않는다")
    void flappingDoesNotFlood() throws Exception {
        for (int i = 0; i < 20; i++) {
            minutes(Result.DOWN, 3);
            minutes(Result.UP, 1);
        }
        assertThat(subjects).containsExactly(DOWN);
    }

    @Test
    @DisplayName("발송에 실패하면 다음 점검에서 다시 보낸다 — 끊김도 복구도")
    void retriesFailedMail() throws Exception {
        mailBroken = true;
        minutes(Result.DOWN, 5);
        assertThat(alert.describe()).contains("메일 발송 실패");
        mailBroken = false;
        minutes(Result.DOWN, 1);
        assertThat(subjects).containsExactly(DOWN);
        mailBroken = true;
        minutes(Result.UP, 5);
        mailBroken = false;
        minutes(Result.UP, 1);
        assertThat(subjects).containsExactly(DOWN, BACK);
        assertThat(alert.describe()).isEqualTo("UP");
    }
}
