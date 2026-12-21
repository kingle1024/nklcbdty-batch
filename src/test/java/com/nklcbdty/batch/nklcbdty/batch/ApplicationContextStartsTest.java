package com.nklcbdty.batch.nklcbdty.batch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

import com.nklcbdty.common.crawler.repository.JobRepository;

// 2026-12: common 0.10.0 의 JPA JobRepository 가 빈 이름 "jobRepository" 를 차지해
// Spring Batch 의 jobRepository 와 충돌, 운영 컨테이너가 기동 단계에서 죽었다
// (BeanDefinitionStoreException ... illegally overridden). 단위 테스트는 컨텍스트를
// 안 띄워 이걸 못 잡았다. 인메모리 H2 로 운영 DB 없이 앱 컨텍스트를 끝까지 띄운다.
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:batch;MODE=MariaDB;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "MAIL_PASSWORD=none",
    "spring.main.lazy-initialization=true",
})
class ApplicationContextStartsTest {

    @Autowired
    ApplicationContext ctx;

    @Test
    @DisplayName("JPA JobRepository 와 Spring Batch JobRepository 가 함께 등록된다")
    void bothJobRepositoriesAreRegistered() {
        assertThat(ctx.getBeanNamesForType(JobRepository.class)).containsExactly("jobMstRepository");
        assertThat(ctx.getBeanNamesForType(org.springframework.batch.core.repository.JobRepository.class))
            .contains("jobRepository");
    }
}
