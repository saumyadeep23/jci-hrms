package in.gov.jci.hrms.testsupport;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.EnvironmentAware;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

/**
 * Last line of defence, applied to EVERY DataSource bean of every test context (auto-configuration in the test classpath): the datasource actually being created
 * must be the isolated disposable database, and no development / production profile may be active. It runs before Flyway or any test can use the datasource, so a
 * @TestPropertySource / environment override / misconfigured profile still fails the context - before a single fixture is written.
 */
@Configuration(proxyBeanMethods = false)
public class TestDataSourceGuardConfiguration {
    @Bean
    static BeanPostProcessor testDataSourceGuard(Environment environment) {
        return new BeanPostProcessor() {
            @Override public Object postProcessBeforeInitialization(Object bean, String beanName) {
                if (bean instanceof DataSource) {
                    TestDatabaseGuard.verifyProfiles(environment.getActiveProfiles());
                    if (bean instanceof HikariDataSource hikari) {
                        TestDatabaseGuard.verify(hikari.getJdbcUrl());
                    } else {
                        try (java.sql.Connection c = ((DataSource) bean).getConnection()) { TestDatabaseGuard.verify(c.getMetaData().getURL()); }
                        catch (java.sql.SQLException e) { throw new IllegalStateException("INTEGRATION TEST SAFETY ABORT: cannot identify the datasource database", e); }
                    }
                }
                return bean;
            }
        };
    }
}
