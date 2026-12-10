package bijnagte.recordbuf.fixture.javaannotations.api;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * The annotation nested in a {@link Keyed} element, which the generator must import because it is
 * written inside another annotation.
 */
@Retention(RetentionPolicy.RUNTIME)
public @interface Inner {
  /** The nested annotation's text. */
  String value();
}
