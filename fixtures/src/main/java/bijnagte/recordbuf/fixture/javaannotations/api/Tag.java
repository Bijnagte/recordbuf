package bijnagte.recordbuf.fixture.javaannotations.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An annotation named like the fixture's nested message {@code Pet.Tag}, whose class literals and
 * enum constant are named like {@code Pet}'s other member types ({@link Kind}, {@link Builder},
 * {@link Shape}). The generated {@code Pet} compiles only when the generator writes these names
 * fully qualified, since an import of them would be hidden by the member types.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
public @interface Tag {
  /** Class literals. */
  Class<?>[] value();

  /** An enum constant. */
  Shape shape();
}
