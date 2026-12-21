package com.nklcbdty.batch.nklcbdty.batch;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;

// 2026-12-21: CloudType 새 파드가 기동 중 운영 DB 외부포트에 Connect timed out 을 맞으면
// 컨텍스트가 죽어 배포가 통째로 실패했다(기존 파드는 같은 DB 에 잘 붙어 있는데도).
// DB 가 안 닿아도 앱은 떠야 한다 — 연결은 배치가 실제로 돌 때 다시 시도한다.
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:mariadb://127.0.0.1:1/none?connectTimeout=500",
    "spring.datasource.username=none",
    "spring.datasource.password=none",
    "MAIL_PASSWORD=none",
})
class BootsWhileDbUnreachableTest {

    @Autowired
    ApplicationContext ctx;

    @Test
    @DisplayName("DB 에 닿지 않아도 애플리케이션 컨텍스트가 뜬다")
    void contextStartsWithoutDb() {
        assertThat(ctx.getBean(org.springframework.batch.core.launch.JobLauncher.class)).isNotNull();
    }
}
