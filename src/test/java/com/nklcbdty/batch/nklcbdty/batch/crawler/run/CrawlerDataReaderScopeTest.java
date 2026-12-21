package com.nklcbdty.batch.nklcbdty.batch.crawler.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.scope.StepScope;
import org.springframework.batch.core.scope.context.StepSynchronizationManager;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;

// 2026-11: crawlerBatchJob 이 컨테이너 기동 첫날만 read_count=7 이고 이후 매일 0 이었다.
// 운영처럼 한 컨텍스트에서 크롤 스텝을 이틀 연속 돌려도 둘째 날 회사 목록이 다시 나오는지 본다.
class CrawlerDataReaderScopeTest {

    @Test
    @DisplayName("같은 컨테이너에서 두 번째 스텝 실행도 회사 목록을 처음부터 다시 읽는다")
    void readerIsFreshForEveryStepExecution() throws Exception {
        try (AnnotationConfigApplicationContext ctx = new AnnotationConfigApplicationContext()) {
            ctx.registerBean(StepScope.class, StepScope::new);
            ctx.registerBean(JobRepository.class, () -> mock(JobRepository.class));
            ctx.registerBean(PlatformTransactionManager.class, ResourcelessTransactionManager::new);
            ctx.register(CrawlerBatchConfig.class);
            ctx.refresh();

            @SuppressWarnings("unchecked")
            ItemReader<String> reader = ctx.getBean("crawlerDataReader", ItemReader.class);

            List<String> day1 = readAll(reader, 1L);
            List<String> day2 = readAll(reader, 2L);

            assertThat(day1).hasSize(7);
            assertThat(day2).isEqualTo(day1);
        }
    }

    private static List<String> readAll(ItemReader<String> reader, long id) throws Exception {
        JobExecution job = new JobExecution(new JobInstance(id, "crawlerBatchJob"), id, new JobParameters());
        StepSynchronizationManager.register(new StepExecution("crawlerProcessingStep", job, id));
        try {
            List<String> items = new ArrayList<>();
            for (String item; (item = reader.read()) != null; ) {
                items.add(item);
            }
            return items;
        } finally {
            StepSynchronizationManager.close();
        }
    }
}
