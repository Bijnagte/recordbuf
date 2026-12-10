package bijnagte.recordbuf.fixture.javaannotations.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A marker for a record component and its constructor parameter, the way a schema framework is told
 * to skip a synthetic carrier component. The fixture puts it on every carrier through {@code
 * carrier_java_annotation}.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
public @interface Skipped {}
