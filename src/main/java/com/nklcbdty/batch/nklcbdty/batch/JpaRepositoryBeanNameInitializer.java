package com.nklcbdty.batch.nklcbdty.batch;

import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.AnnotationConfigUtils;

/**
 * {@link JpaRepositoryBeanNameGenerator} 를 설정 클래스 처리기에 물린다.
 * META-INF/spring.factories 로 등록해 운영 기동과 {@code @SpringBootTest} 가 같은 경로를 탄다.
 */
public class JpaRepositoryBeanNameInitializer
        implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        context.getBeanFactory().registerSingleton(
            AnnotationConfigUtils.CONFIGURATION_BEAN_NAME_GENERATOR, new JpaRepositoryBeanNameGenerator());
    }
}
