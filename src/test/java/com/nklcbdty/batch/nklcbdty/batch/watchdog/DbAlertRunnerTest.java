package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;
import org.springframework.boot.actuate.health.SimpleStatusAggregator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.javamail.JavaMailSender;

import com.nklcbdty.batch.nklcbdty.batch.watchdog.DbProbe.Result;

class DbAlertRunnerTest {

    private final DataSource dataSource = mock(DataSource.class);
    private final ApplicationContextRunner app = new ApplicationContextRunner()
        .withInitializer(c -> c.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor()))
        .withBean(DataSource.class, () -> dataSource)
        .withBean(JavaMailSender.class, () -> mock(JavaMailSender.class))
        .withUserConfiguration(DbAlertRunner.class)
        .withPropertyValues("watchdog.service-url=http://127.0.0.1:1");

    private static boolean running() {
        return Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("db-alert"));
    }

    @Test
    @DisplayName("lazy 앱에서도 감시 스레드가 뜬다")
    void startsEvenWhenLazy() {
        // 빈을 꺼내지 않고 본다. 꺼내면 lazy 여도 떠 버린다.
        app.withPropertyValues("watchdog.mail-to=a@example.com").run(c -> assertThat(running()).isTrue());
    }

    @Test
    @DisplayName("받는 주소가 비면 꺼지고, 어느 쪽이든 전체 health 는 그대로다")
    void healthDoesNotAffectOverall() {
        app.run(c -> assertStatus(c.getBean(DbAlertRunner.class), "DISABLED"));
        app.withPropertyValues("watchdog.mail-to=a@example.com")
            .run(c -> assertStatus(c.getBean(DbAlertRunner.class), "WATCHING"));
    }

    private static void assertStatus(DbAlertRunner runner, String code) {
        Status status = runner.health().getStatus();
        assertThat(status.getCode()).isEqualTo(code);
        assertThat(new SimpleStatusAggregator().getAggregateStatus(Status.UP, status)).isEqualTo(Status.UP);
    }

    @Test
    @DisplayName("batch 자신의 DB 는 커넥션을 실제로 얻어 본다")
    void checksOwnDatabase() throws Exception {
        Connection connection = mock(Connection.class);
        when(connection.isValid(anyInt())).thenReturn(true);
        when(dataSource.getConnection()).thenReturn(connection).thenThrow(new SQLException("Connect timed out"));
        assertThat(DbAlertRunner.checkOwn(dataSource)).isEqualTo(Result.UP);
        assertThat(DbAlertRunner.checkOwn(dataSource)).isEqualTo(Result.DOWN);
    }
}
