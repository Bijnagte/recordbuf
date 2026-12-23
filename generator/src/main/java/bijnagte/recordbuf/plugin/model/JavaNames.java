package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.JavaKeywords;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Naming helpers. We use simple, predictable rules:
 *
 * <ul>
 *   <li>{@link #cap(String)} capitalizes the first letter (for type names).
 *   <li>{@link #camel(String)} converts {@code foo_bar_baz} → {@code fooBarBaz}.
 *   <li>{@link #component(String)} is {@code camel} with an upper-case start lowered.
 *   <li>{@link #usable(String)} appends an underscore to a name a record component cannot have.
 *   <li>{@link #snakeUpper(String)} produces an UPPER_SNAKE constant name.
 * </ul>
 */
public final class JavaNames {
  /**
   * Names a record component cannot have besides the reserved words: those Java forbids (JLS
   * 8.10.3), and those of the generated no-argument methods and the carrier components.
   */
  private static final Set<String> TAKEN_COMPONENT_NAMES =
      Set.of(
          "builder",
          "clone",
          "finalize",
          "getClass",
          "hashCode",
          "jsonExtras",
          "notify",
          "notifyAll",
          "requireRecognizedEnums",
          "toBuilder",
          "toByteArray",
          "toString",
          "unknownFields",
          "unrecognizedEnums",
          "wait",
          "withoutUnrecognizedNames");

  private JavaNames() {}

  public static String cap(String s) {
    if (s == null || s.isEmpty()) {
      return s;
    }
    return Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  /**
   * The file's name without directory and extension: {@code petstore/v1/pet.proto} → {@code pet}.
   */
  public static String fileStem(String protoFileName) {
    String stem = protoFileName;
    int slash = stem.lastIndexOf('/');
    if (slash >= 0) {
      stem = stem.substring(slash + 1);
    }
    int dot = stem.indexOf('.');
    return dot >= 0 ? stem.substring(0, dot) : stem;
  }

  public static String camel(String s) {
    if (s == null || s.isEmpty()) {
      return s;
    }
    // Drop each '_' and capitalize the letter after it.
    StringBuilder out = new StringBuilder(s.length());
    boolean capNext = false;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '_') {
        capNext = true;
      } else {
        out.append(capNext ? Character.toUpperCase(c) : c);
        capNext = false;
      }
    }
    return out.toString();
  }

  /**
   * The record component name of a proto field: {@link #camel(String)}, with the first letter
   * lower-cased when the camel name starts upper-case. Only that first letter changes, so {@code
   * _field_name3} → {@code fieldName3}, {@code FIELD_NAME11} → {@code fIELDNAME11} and {@code
   * field_name2} is unchanged. The lower-case start is what Checkstyle's MemberName rule requires.
   */
  public static String component(String protoName) {
    String camel = camel(protoName);
    if (camel.isEmpty() || !Character.isUpperCase(camel.charAt(0))) {
      return camel;
    }
    return Character.toLowerCase(camel.charAt(0)) + camel.substring(1);
  }

  /**
   * {@code name} as a record component: with a trailing underscore when it is a reserved word or
   * one the record already uses ({@code default} → {@code default_}, {@code hashCode} → {@code
   * hashCode_}), otherwise unchanged. {@link #camel(String)} drops every underscore, so the result
   * is never another field's name.
   */
  public static String usable(String name) {
    return TAKEN_COMPONENT_NAMES.contains(name) ? name + "_" : JavaKeywords.safe(name);
  }

  public static String snakeUpper(String s) {
    return s.toUpperCase(Locale.ROOT).replace('-', '_');
  }

  /**
   * The camel-cased field names protoc's Java generator appends an underscore to, because their
   * getter would clash with a method every protobuf-java message has.
   */
  private static final Set<String> PROTOBUF_JAVA_FORBIDDEN =
      Set.of(
          "allFields",
          "cachedSize",
          "class",
          "defaultInstanceForType",
          "descriptorForType",
          "initializationErrorString",
          "parserForType",
          "serializedSize",
          "unknownFields");

  /**
   * The protobuf-java accessor stem of a field: {@link #protobufJavaAccessor(String)}, with the
   * underscore protoc appends to a name that would clash ({@code class} → {@code Class_}, read by
   * {@code getClass_()}). A oneof's own name takes no underscore, so it uses the plain stem.
   */
  public static String protobufJavaFieldAccessor(String protoName) {
    String stem = Objects.requireNonNull(protobufJavaAccessor(protoName));
    return PROTOBUF_JAVA_FORBIDDEN.contains(component(protoName)) ? stem + "_" : stem;
  }

  /**
   * Converts a protobuf field name to protobuf-java's accessor stem (the name part after get/set in
   * method names like {@code getField0Name5}), following protoc's Java naming rule.
   *
   * <p>Protoc's rule (UnderscoresToCamelCase with first letter capitalized):
   *
   * <ul>
   *   <li>Underscores are dropped and cause the next letter (if any) to be capitalized.
   *   <li>Digits cause the next letter (if any) to be capitalized.
   *   <li>The first character is always capitalized.
   * </ul>
   *
   * <p>Examples: {@code field_name} → {@code FieldName}, {@code field0name5} → {@code Field0Name5},
   * {@code field_0_name6} → {@code Field0Name6}.
   *
   * @param protoName the proto field name (typically snake_case), or null
   * @return the accessor stem for use in protobuf-java method names, or null if protoName is null
   */
  public static @Nullable String protobufJavaAccessor(@Nullable String protoName) {
    if (protoName == null || protoName.isEmpty()) {
      return protoName;
    }
    StringBuilder out = new StringBuilder(protoName.length());
    boolean capNext = true; // First character is always capitalized.
    for (int i = 0; i < protoName.length(); i++) {
      char c = protoName.charAt(i);
      if (c == '_') {
        capNext = true; // Skip underscore, capitalize next letter.
      } else if (Character.isDigit(c)) {
        out.append(c);
        capNext = true; // Capitalize next letter after digit.
      } else if (Character.isLetter(c)) {
        out.append(capNext ? Character.toUpperCase(c) : c);
        capNext = false;
      } else {
        // Other characters (should not occur in valid proto field names).
        out.append(c);
        capNext = false;
      }
    }
    return out.toString();
  }
}
