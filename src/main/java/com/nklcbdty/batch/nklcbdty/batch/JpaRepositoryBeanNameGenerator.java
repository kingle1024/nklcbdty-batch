package com.nklcbdty.batch.nklcbdty.batch;

import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.BeanNameGenerator;
import org.springframework.context.annotation.AnnotationBeanNameGenerator;
import org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator;
import org.springframework.context.annotation.ScannedGenericBeanDefinition;

/**
 * nklcbdty-common 의 {@code com.nklcbdty.common.crawler.repository.JobRepository}(Job_mst 용 JPA
 * 저장소)는 기본 빈 이름이 {@code jobRepository} 라 Spring Batch 의 {@code jobRepository} 와 겹친다.
 * 그러면 컨텍스트가 {@code BeanDefinitionStoreException ... illegally overridden} 으로 기동 단계에서
 * 죽는다 — 2026-12 운영 컨테이너가 이 때문에 계속 재시작했다. JPA 쪽만 {@code jobMstRepository} 로 바꾼다.
 * 주입은 전부 타입 기준이라 이름이 바뀌어도 영향이 없다.
 *
 * <p>Spring Data 3.2 의 {@code @EnableJpaRepositories} 엔 {@code nameGenerator} 속성이 없어서,
 * 컨텍스트 전체 이름 생성기로 등록한다({@link JpaRepositoryBeanNameInitializer}). 그 경우 컴포넌트 스캔과
 * {@code @Import} 이름도 이 클래스가 정하게 되므로, 저장소가 아닌 빈은 스프링 기본 규칙을 그대로 따른다:
 * 스캔한 빈은 짧은 이름, import 한 설정 클래스는 전체 클래스명.
 */
public class JpaRepositoryBeanNameGenerator implements BeanNameGenerator {

    static final String BATCH_JOB_REPOSITORY = "jobRepository";
    static final String JOB_MST_REPOSITORY = "jobMstRepository";

    private static final BeanNameGenerator SHORT = AnnotationBeanNameGenerator.INSTANCE;
    private static final BeanNameGenerator FULLY_QUALIFIED = FullyQualifiedAnnotationBeanNameGenerator.INSTANCE;

    @Override
    public String generateBeanName(BeanDefinition definition, BeanDefinitionRegistry registry) {
        if (definition instanceof AnnotatedBeanDefinition annotated && annotated.getMetadata().isInterface()) {
            // Spring Data 가 저장소 인터페이스마다 넘기는 정의
            String name = SHORT.generateBeanName(definition, registry);
            return BATCH_JOB_REPOSITORY.equals(name) ? JOB_MST_REPOSITORY : name;
        }
        if (definition instanceof ScannedGenericBeanDefinition) {
            return SHORT.generateBeanName(definition, registry);
        }
        return FULLY_QUALIFIED.generateBeanName(definition, registry);
    }
}
