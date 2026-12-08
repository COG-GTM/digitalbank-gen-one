package io.digisic.bank.config;

import java.util.Collections;

import org.hibernate.boot.Metadata;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.integrator.spi.Integrator;
import org.hibernate.jpa.boot.spi.IntegratorProvider;
import org.hibernate.service.spi.SessionFactoryServiceRegistry;
import org.springframework.boot.autoconfigure.orm.jpa.HibernatePropertiesCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.digisic.bank.model.TransactionNumberSeq;

/**
 * Every AccountTransaction eagerly loads its TransactionNumberSeq, which Hibernate
 * otherwise fetches with one select per transaction. Batch-loading that entity
 * (equivalent to {@code @BatchSize} on TransactionNumberSeq) loads the numbers for
 * a list of transactions with a few {@code id in (...)} selects instead.
 */
@Configuration
public class TransactionNumberBatchFetchConfig {

	static final int TRANSACTION_NUMBER_BATCH_SIZE = 100;

	@Bean
	public HibernatePropertiesCustomizer transactionNumberBatchFetch() {
		Integrator integrator = new Integrator() {

			@Override
			public void integrate(Metadata metadata, SessionFactoryImplementor sessionFactory,
					SessionFactoryServiceRegistry serviceRegistry) {
				metadata.getEntityBinding(TransactionNumberSeq.class.getName())
						.setBatchSize(TRANSACTION_NUMBER_BATCH_SIZE);
			}

			@Override
			public void disintegrate(SessionFactoryImplementor sessionFactory,
					SessionFactoryServiceRegistry serviceRegistry) {
			}
		};
		IntegratorProvider integratorProvider = () -> Collections.singletonList(integrator);
		return properties -> properties.put("hibernate.integrator_provider", integratorProvider);
	}
}
