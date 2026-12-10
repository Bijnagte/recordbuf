package io.github.bijnagte.petstore.config;

import jakarta.enterprise.inject.Produces;
import jakarta.inject.Qualifier;
import jakarta.inject.Singleton;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import org.hibernate.validator.messageinterpolation.ParameterMessageInterpolator;

/**
 * The {@link Validator} the gRPC services and the GraphQL mutations use. REST validates with
 * Quarkus's own validator ({@code @Valid} on the resource methods); this one comes from the same
 * factory, with a message interpolator of its own, because Quarkus's resolves the message language
 * through a resolver that SmallRye GraphQL registers, and that resolver throws a {@code
 * NullPointerException} on an event-loop thread that has served a GraphQL subscription (it finds
 * the subscription's context left on the thread, with no data-fetching environment in it). gRPC
 * calls run on those threads. The GraphQL mutations use it for a second reason: a {@code
 * ConstraintViolationException} from a data fetcher is rendered by SmallRye as its own {@code
 * ValidationError}, so the mutation throws its own exception instead. {@link
 * ParameterMessageInterpolator} resolves no language and needs no Jakarta EL.
 *
 * <p>The validator is not built with {@code Validation.byProvider(HibernateValidator.class)}: a
 * native executable has no standard Hibernate Validator provider, Quarkus bootstraps its own with
 * the constraints it found at build time, so the factory has to be Quarkus's.
 */
public class ValidationConfig {

  /** Marks the validator the gRPC services and the GraphQL mutations use. */
  @Qualifier
  @Retention(RetentionPolicy.RUNTIME)
  public @interface GrpcValidator {}

  @Produces
  @Singleton
  @GrpcValidator
  Validator grpcValidator(ValidatorFactory factory) {
    return factory
        .usingContext()
        .messageInterpolator(new ParameterMessageInterpolator())
        .getValidator();
  }
}
