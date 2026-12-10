package bijnagte.recordbuf.fixture.javaannotations.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An annotation whose argument is another annotation, like a federation {@code @Key(fields
 * = @FieldSet("id"))}: the shape that needs the nested annotation type imported.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Keyed {
  /** The nested annotation. */
  Inner key();
}
