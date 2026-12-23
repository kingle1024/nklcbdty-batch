package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.health.SimpleStatusAggregator;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.LazyInitializationBeanFactoryPostProcessor;

class ServiceWatchdogRunnerTest {

    private final ApplicationContextRunner app = new ApplicationContextRunner()
        .withInitializer(c -> c.addBeanFactoryPostProcessor(new LazyInitializationBeanFactoryPostProcessor()))
        .withUserConfiguration(ServiceWatchdogRunner.class)
        .withPropertyValues("watchdog.service-url=http://127.0.0.1:1", "watchdog.deployment-url=http://127.0.0.1:1/d");

    private static boolean running() {
        return Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("service-watchdog"));
    }

    @Test
    @DisplayName("키가 있으면 lazy 앱에서도 감시 스레드가 뜨고, 앱이 내려가면 같이 끝난다")
    void startsEvenWhenLazy() {
        // 빈을 꺼내지 않고 본다. 꺼내면 lazy 여도 떠 버린다.
        app.withPropertyValues("watchdog.cloudtype-token=abc123").run(c -> assertThat(running()).isTrue());
        assertThat(running()).isFalse();
    }

    @Test
    @DisplayName("키가 없거나 한글 안내문이면 꺼지고, 전체 health 는 그대로다")
    void disabledWithoutUsableKey() {
        app.run(c -> {
            Status status = c.getBean(ServiceWatchdogRunner.class).health().getStatus();
            assertThat(status.getCode()).isEqualTo("DISABLED");
            assertThat(new SimpleStatusAggregator().getAggregateStatus(Status.UP, status)).isEqualTo(Status.UP);
        });
        app.withPropertyValues("watchdog.cloudtype-token=여기에 토큰").run(c -> {
            assertThat(running()).isFalse();
            assertThat(c.getBean(ServiceWatchdogRunner.class).health().getStatus().getCode()).isEqualTo("KEY_MALFORMED");
        });
    }
}
