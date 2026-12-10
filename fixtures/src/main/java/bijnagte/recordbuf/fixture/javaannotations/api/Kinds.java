package bijnagte.recordbuf.fixture.javaannotations.api;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * An annotation with one element per Java annotation value kind. The {@code java_annotation}
 * fixture sets every element, so the generated record compiles only when the generator writes each
 * value as a literal of its kind, and the test reads each one back.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface Kinds {

  /** An enum nested in the annotation, so the generator imports a nested type. */
  enum Mode {
    /** The first constant. */
    FAST,
    /** The second constant. */
    SAFE
  }

  /** A string. */
  String text();

  /** A boolean. */
  boolean flag();

  /** A byte, set from an int. */
  byte smallByte();

  /** A short, set from an int. */
  short smallShort();

  /** An int. */
  int count();

  /** A long beyond the int range. */
  long big();

  /** A float. */
  float ratio();

  /** A double. */
  double precise();

  /** A char that needs escaping. */
  char separator();

  /** A class literal. */
  Class<?> type();

  /** A constant of the nested enum. */
  Mode mode();

  /** A nested annotation. */
  Inner inner();

  /** An array of strings. */
  String[] names();

  /** An array left empty. */
  int[] none();

  /** An array of annotations. */
  Inner[] inners();
}
