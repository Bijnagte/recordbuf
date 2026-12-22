package bijnagte.recordbuf.fixture.avro;

import org.apache.avro.util.ClassSecurityValidator;

/**
 * Tells Avro which generated classes it may instantiate. The API for that is not in every Avro
 * version the suite runs on ({@code -Pcompat}); without it, Avro reads the packages from the system
 * property the build sets, and there is nothing to do here.
 */
public final class AvroTrust {

  private static final boolean AVAILABLE = available();

  private AvroTrust() {}

  /** Whether this Avro version has {@code ClassSecurityValidator}. */
  public static boolean hasValidator() {
    return AVAILABLE;
  }

  /** Trusts the named classes, next to what is trusted already. */
  public static void trust(String... classNames) {
    if (AVAILABLE) {
      Validator.trust(classNames);
    }
  }

  private static boolean available() {
    try {
      Class.forName("org.apache.avro.util.ClassSecurityValidator");
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }

  /** Apart, so an Avro version without the class never loads code that names it. */
  private static final class Validator {
    /** Adds only what is not trusted yet: each addition wraps the validator before it. */
    private static void trust(String... classNames) {
      ClassSecurityValidator.Builder added = ClassSecurityValidator.builder();
      boolean any = false;
      for (String name : classNames) {
        if (!isTrusted(name)) {
          added.add(name);
          any = true;
        }
      }
      if (any) {
        ClassSecurityValidator.setGlobal(
            ClassSecurityValidator.composite(ClassSecurityValidator.getGlobal(), added.build()));
      }
    }

    private static boolean isTrusted(String name) {
      try {
        ClassSecurityValidator.validate(Class.forName(name));
        return true;
      } catch (SecurityException notTrusted) {
        return false;
      } catch (ClassNotFoundException e) {
        throw new IllegalArgumentException("no class " + name, e);
      }
    }
  }
}
