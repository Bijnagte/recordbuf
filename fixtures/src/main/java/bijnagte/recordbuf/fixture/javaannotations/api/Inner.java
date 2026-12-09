package bijnagte.recordbuf.fixture.javaannotations.api;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

/**
 * The annotation nested in a {@link Keyed} argument, which the generator must import because it is
 * written in the argument text of another annotation.
 */
@Retention(RetentionPolicy.RUNTIME)
public @interface Inner {
  /** The nested annotation's text. */
  String value();
}
