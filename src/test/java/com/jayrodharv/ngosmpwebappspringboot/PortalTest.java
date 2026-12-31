package com.jayrodharv.ngosmpwebappspringboot;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;

// Do not let a developer's normal datasource become a Flyway test target.
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = {
    "app.upload.dir=target/test-uploads",
    "spring.datasource.url=jdbc:mariadb://127.0.0.1:${NGO_TEST_PORT}/ngo_test",
    "spring.datasource.username=ngo",
    "spring.datasource.password=${NGO_TEST_PASSWORD}",
    "spring.flyway.url=jdbc:mariadb://127.0.0.1:${NGO_TEST_PORT}/ngo_test",
    "spring.flyway.user=ngo",
    "spring.flyway.password=${NGO_TEST_PASSWORD}"
})
@interface PortalTest {}
