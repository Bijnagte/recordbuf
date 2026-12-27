package bijnagte.recordbuf.runtime.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * No two elements of the collection are equal; {@code null} is valid. The {@code unique_items}
 * member of {@code (recordbuf.constraints)} puts it on a repeated field: Jakarta Validation has no
 * such constraint, and those of its implementations would tie the generated code to one of them.
 */
@Documented
@Constraint(validatedBy = UniqueItemsValidator.class)
@Target({
  ElementType.METHOD,
  ElementType.FIELD,
  ElementType.ANNOTATION_TYPE,
  ElementType.CONSTRUCTOR,
  ElementType.PARAMETER,
  ElementType.TYPE_USE
})
@Retention(RetentionPolicy.RUNTIME)
public @interface UniqueItems {

  /** The message of a violation. */
  String message() default "must only contain unique elements";

  /** The validation groups the constraint belongs to. */
  Class<?>[] groups() default {};

  /** Metadata for clients of the validation. */
  Class<? extends Payload>[] payload() default {};
}
