package com.nklcbdty.batch.nklcbdty.batch;

import org.springframework.batch.core.configuration.support.DefaultBatchConfiguration;
import org.springframework.batch.support.DatabaseType;
import org.springframework.context.annotation.Configuration;

/**
 * Spring Batch 기반 빈(jobRepository·jobLauncher·jobExplorer).
 *
 * <p>Boot 의 자동 설정은 jobRepository 를 만들 때 DB 메타데이터로 DB 종류를 알아내느라 기동 중에
 * 운영 DB 에 접속한다. CloudType 새 파드가 그 순간 {@code Connect timed out} 을 맞으면 컨텍스트가 죽어
 * 배포가 통째로 실패했다(2026-12-21). 운영 DB 는 MariaDB 하나뿐이니 고정해서 기동을 DB 와 떼어 놓는다.
 * 이 클래스가 있으면 Boot 의 BatchAutoConfiguration 은 물러난다 — 앱 시작 시 잡 자동 실행
 * ({@code spring.batch.job.enabled=false})과 스키마 초기화(never)는 원래 꺼 두었으므로 잃는 것이 없다.
 */
@Configuration
public class BatchInfrastructureConfig extends DefaultBatchConfiguration {

    @Override
    protected String getDatabaseType() {
        return DatabaseType.MARIADB.name();
    }
}
