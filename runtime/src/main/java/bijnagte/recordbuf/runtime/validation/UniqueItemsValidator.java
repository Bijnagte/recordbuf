package bijnagte.recordbuf.runtime.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/** Checks {@link UniqueItems}; a {@code Validator} makes it. */
public final class UniqueItemsValidator implements ConstraintValidator<UniqueItems, Collection<?>> {

  /** For the {@code Validator}. */
  public UniqueItemsValidator() {}

  @Override
  public boolean isValid(@Nullable Collection<?> value, ConstraintValidatorContext context) {
    if (value == null || value.size() < 2) {
      return true;
    }
    Set<@Nullable Object> seen = new HashSet<>();
    for (Object element : value) {
      if (!seen.add(element)) {
        return false;
      }
    }
    return true;
  }
}
