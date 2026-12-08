package io.github.bijnagte.petstore.config;

import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Qualifier;
import jakarta.inject.Singleton;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.hibernate.validator.HibernateValidator;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;

/**
 * The {@link Validator} the gRPC services use. REST validates with Quarkus's own validator
 * ({@code @Valid} on the resource methods); this one is a plain Hibernate Validator, built here
 * because Quarkus's resolves the message language through a resolver that SmallRye GraphQL
 * registers, and that resolver throws a {@code NullPointerException} on an event-loop thread that
 * has served a GraphQL subscription (it finds the subscription's context left on the thread, with
 * no data-fetching environment in it). gRPC calls run on those threads. Interpolating with {@link
 * ParameterMessageInterpolator} also needs no Jakarta EL.
 */
public class ValidationConfig {

  /** Marks the validator the gRPC services use. */
  @Qualifier
  @Retention(RetentionPolicy.RUNTIME)
  public @interface GrpcValidator {}

  @Produces
  @Singleton
  @GrpcValidator
  ValidatorFactory grpcValidatorFactory() {
    return Validation.byProvider(HibernateValidator.class)
        .configure()
        .messageInterpolator(new ParameterMessageInterpolator())
        .buildValidatorFactory();
  }

  @Produces
  @Singleton
  @GrpcValidator
  Validator grpcValidator(@GrpcValidator ValidatorFactory factory) {
    return factory.getValidator();
  }

  void close(@Disposes @GrpcValidator ValidatorFactory factory) {
    factory.close();
  }
}
