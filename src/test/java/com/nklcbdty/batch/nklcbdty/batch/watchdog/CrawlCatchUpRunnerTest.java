package com.nklcbdty.batch.nklcbdty.batch.watchdog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationContext;

import com.nklcbdty.batch.nklcbdty.batch.crawler.dto.CrawledData;

/** 진짜 스프링 배치 기록(H2)으로 본다. 진짜 수집 잡을 돌리되 회사별 호출만 막아 밖으로 요청이 나가지 않는다. */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:catchup;MODE=MariaDB;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "MAIL_PASSWORD=none",
    "WATCHDOG_MAIL_TO=",
    "watchdog.service-url=http://127.0.0.1:1",
    "spring.sql.init.mode=always",
    "spring.sql.init.schema-locations=classpath:org/springframework/batch/core/schema-h2.sql",
})
class CrawlCatchUpRunnerTest {

    @MockBean(name = "crawlerDataProcessor")
    ItemProcessor<String, CrawledData> crawlerDataProcessor;

    @Autowired
    ApplicationContext ctx;

    @Test
    @DisplayName("lazy 앱에서도 스레드가 뜨고 health 에 상태가 보인다")
    void starts() {
        assertThat(Thread.getAllStackTraces().keySet()).anyMatch(t -> t.getName().equals("crawl-catch-up"));
        assertThat(ctx.getBean(CrawlCatchUpRunner.class).health().getStatus().getCode()).isEqualTo("WATCHING");
        assertThat(ctx.getBeanNamesForType(Job.class)).contains("crawlerBatchJob");
    }

    @Test
    @DisplayName("보충 실행이 날짜와 함께 기록되고, 같은 날짜로는 두 번 돌지 않는다")
    void recordsCatchUp() throws Exception {
        var crawls = ctx.getBean(CrawlCatchUpRunner.class).crawls;

        assertThat(crawls.recent()).isEmpty();
        assertThat(crawls.run("2026-12-28")).isEqualTo(BatchStatus.COMPLETED);
        assertThat(crawls.recent()).singleElement().satisfies(r -> {
            assertThat(r.catchUpDate()).isEqualTo("2026-12-28");
            assertThat(r.status()).isEqualTo(BatchStatus.COMPLETED);
            assertThat(r.created()).isBetween(Instant.now().minus(Duration.ofMinutes(1)), Instant.now());
        });
        verify(crawlerDataProcessor, times(7)).process(anyString());
        assertThatThrownBy(() -> crawls.run("2026-12-28")).isInstanceOf(JobInstanceAlreadyCompleteException.class);
    }
}
