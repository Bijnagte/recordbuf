package io.github.bijnagte.petstore.config;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import jakarta.inject.Singleton;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.AccessibleObject;
import java.util.Map;
import org.hibernate.accessor.AccessorFactory;
import org.hibernate.accessor.spi.AccessContext;
import org.hibernate.accessor.spi.AccessorConfiguration;
import org.hibernate.validator.HibernateValidator;

/**
 * Provides a plain Jakarta {@link Validator} backed by Hibernate Validator. The generated records
 * carry Jakarta constraint annotations but no {@code @Introspected}, which Micronaut's own
 * validation module needs, so the transports call this validator themselves.
 *
 * <p>In a native executable the validator reads constraint values through reflection. Hibernate
 * Validator's default accessors define classes at runtime, which a native image cannot do, and its
 * lookup-based access calls a caller-sensitive JDK method through a method handle, so the
 * reflection accessors here get an {@link AccessContext} that calls those methods directly.
 */
@Factory
class ValidationConfig {

  private static final String NATIVE_IMAGE_CODE = "org.graalvm.nativeimage.imagecode";

  @Singleton
  @Bean(preDestroy = "close")
  ValidatorFactory validatorFactory() {
    if (System.getProperty(NATIVE_IMAGE_CODE) == null) {
      return Validation.buildDefaultValidatorFactory();
    }
    return Validation.byProvider(HibernateValidator.class)
        .configure()
        .accessorFactory(
            AccessorFactory.reflection(new AccessorConfiguration(new DirectAccess(), Map.of())))
        .buildValidatorFactory();
  }

  @Singleton
  Validator validator(ValidatorFactory factory) {
    return factory.getValidator();
  }

  private static final class DirectAccess implements AccessContext {

    private final MethodHandles.Lookup lookup = MethodHandles.lookup();

    @Override
    public MethodHandles.Lookup lookup() {
      return lookup;
    }

    @Override
    public void ensureReads(Module target) {
      lookup.lookupClass().getModule().addReads(target);
    }

    @Override
    public void makeAccessible(AccessibleObject member) {
      member.setAccessible(true);
    }
  }
}
