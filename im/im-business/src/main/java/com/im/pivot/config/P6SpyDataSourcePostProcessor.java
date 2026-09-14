package com.im.pivot.config;

import com.p6spy.engine.spy.P6DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import javax.sql.DataSource;

/**
 * 数据源包装器，用于开启 SQL 日志记录
 */
@Component
public class P6SpyDataSourcePostProcessor implements BeanPostProcessor, Ordered {
    private static final Logger log = LoggerFactory.getLogger(P6SpyDataSourcePostProcessor.class);

    /**
     * 初始化数据源时，包装为 P6DataSource，开启 SQL 日志记录
     */
    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
        if (bean instanceof DataSource && !(bean instanceof P6DataSource)) {
            log.info("p6spy 已包装 DataSource [{}]，SQL 日志将显示完整参数", beanName);
            return new P6DataSource((DataSource) bean);
        }
        return bean;
    }

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}