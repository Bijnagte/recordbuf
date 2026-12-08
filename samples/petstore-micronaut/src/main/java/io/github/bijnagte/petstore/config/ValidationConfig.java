package io.github.bijnagte.petstore.config;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import jakarta.inject.Singleton;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

/**
 * Provides a plain Jakarta {@link Validator} backed by Hibernate Validator. The generated records
 * carry Jakarta constraint annotations but no {@code @Introspected}, which Micronaut's own
 * validation module needs, so the transports call this validator themselves.
 */
@Factory
class ValidationConfig {

  @Singleton
  @Bean(preDestroy = "close")
  ValidatorFactory validatorFactory() {
    return Validation.buildDefaultValidatorFactory();
  }

  @Singleton
  Validator validator(ValidatorFactory factory) {
    return factory.getValidator();
  }
}
