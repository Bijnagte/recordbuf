package bijnagte.recordbuf.fixture.javaannotations.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A string-valued annotation that applies to a type, a record component and a constructor
 * parameter. The {@code java_annotation} fixture puts it on a record and on fields to prove an
 * annotation argument survives into the generated source.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
public @interface Label {
  /** The label text. */
  String value();
}
