package bijnagte.recordbuf.plugin.model;

import bijnagte.recordbuf.codegen.source.JavaKeywords;
import bijnagte.recordbuf.codegen.source.TypeRef;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import recordbuf.AnnotationValue;
import recordbuf.EnumConstant;

/**
 * One Java annotation a {@code .proto} adds to generated code through {@code
 * recordbuf.java_annotation}, {@code oneof_java_annotation}, {@code field_java_annotation} or
 * {@code carrier_java_annotation}: the annotation type and its elements as typed values, converted
 * and checked from the option's {@code recordbuf.JavaAnnotation} message by {@link #from}. A writer
 * receives only values it can write as valid Java literals; it does not know whether they match the
 * annotation's declaration.
 *
 * @param type the annotation type
 * @param elements the annotation's elements, in the order written, with distinct names
 */
public record JavaAnnotation(TypeRef type, List<Element> elements) {

  /** Takes an immutable copy of the elements. */
  public JavaAnnotation {
    elements = List.copyOf(elements);
  }

  /**
   * One element of an annotation.
   *
   * @param name the element name, {@code value} when the option leaves it out
   * @param value the element's value
   */
  public record Element(String name, Value value) {}

  /** An element value, or one item of an {@link ArrayValue}: one per Java annotation value kind. */
  public sealed interface Value
      permits StringValue,
          BoolValue,
          IntValue,
          LongValue,
          FloatValue,
          DoubleValue,
          CharValue,
          ClassLiteralValue,
          EnumValue,
          NestedValue,
          ArrayValue {}

  /**
   * A string literal.
   *
   * @param value the string, unescaped
   */
  public record StringValue(String value) implements Value {}

  /**
   * A boolean literal.
   *
   * @param value the boolean
   */
  public record BoolValue(boolean value) implements Value {}

  /**
   * An int literal, which Java also narrows to a {@code byte}, {@code short} or {@code char}
   * element when the constant fits.
   *
   * @param value the int
   */
  public record IntValue(int value) implements Value {}

  /**
   * A long literal.
   *
   * @param value the long
   */
  public record LongValue(long value) implements Value {}

  /**
   * A float literal; finite.
   *
   * @param value the float
   */
  public record FloatValue(float value) implements Value {}

  /**
   * A double literal; finite.
   *
   * @param value the double
   */
  public record DoubleValue(double value) implements Value {}

  /**
   * A char literal.
   *
   * @param value the char, unescaped
   */
  public record CharValue(char value) implements Value {}

  /**
   * A class literal of a reference type.
   *
   * @param type the class
   */
  public record ClassLiteralValue(TypeRef type) implements Value {}

  /**
   * An enum constant.
   *
   * @param type the enum type
   * @param constant the constant's name
   */
  public record EnumValue(TypeRef type, String constant) implements Value {}

  /**
   * A nested annotation.
   *
   * @param annotation the annotation
   */
  public record NestedValue(JavaAnnotation annotation) implements Value {}

  /**
   * An array; Java has no array of arrays as an annotation value, so no item is an array.
   *
   * @param values the items, in order
   */
  public record ArrayValue(List<Value> values) implements Value {
    /** Takes an immutable copy of the items. */
    public ArrayValue {
      values = List.copyOf(values);
    }
  }

  /**
   * Converts an option value.
   *
   * @param option the option's name, for the error message
   * @param element what the option is set on, such as {@code message "Pet"}, for the error message
   * @param index the value's 1-based position among the option's values, for the error message
   * @param value the option value
   * @return the annotation
   * @throws IllegalStateException naming the option, the element, the path to the invalid part of
   *     the value (such as {@code value 2 (a.b.Key) > element "fields" > annotation > element 1})
   *     and the reason, when a type name is not a canonical Java name (two or more identifiers
   *     joined by dots, with no {@code $}, no reserved word, and not ending in a name a type cannot
   *     have, such as {@code var}), an element name or enum constant is not a Java identifier, a
   *     name holds a character Java ignores in identifiers, two elements share a name, a value is
   *     missing, an array holds an array, a named item or items of different kinds, a char is not
   *     one UTF-16 code unit, or a float or double is not finite
   */
  static JavaAnnotation from(
      String option, String element, int index, recordbuf.JavaAnnotation value) {
    String root =
        value.getType().isEmpty()
            ? "value " + index
            : "value " + index + " (" + value.getType() + ")";
    return new Converter(option + " on " + element).annotation(value, root);
  }

  /** Converts one option value, carrying the error message's prefix. */
  private record Converter(String owner) {

    JavaAnnotation annotation(recordbuf.JavaAnnotation proto, String path) {
      String typePath = child(path, "type");
      if (proto.getType().isEmpty()) {
        throw invalid(typePath, "the annotation has no type");
      }
      TypeRef type = qualifiedType(proto.getType(), typePath);
      List<Element> elements = new ArrayList<>(proto.getElementCount());
      Set<String> names = new HashSet<>();
      for (int i = 0; i < proto.getElementCount(); i++) {
        AnnotationValue element = proto.getElement(i);
        String elementPath =
            child(
                path,
                element.hasName() && !element.getName().isEmpty()
                    ? "element \"" + element.getName() + "\""
                    : "element " + (i + 1));
        String name = element.hasName() ? element.getName() : "value";
        if (name.isEmpty()) {
          throw invalid(elementPath, "the element name is empty; leave it out to mean value");
        }
        identifier(name, "an element name", elementPath);
        if (!names.add(name)) {
          throw invalid(
              elementPath,
              "more than one element is named \""
                  + name
                  + "\" (an element without a name is named value)");
        }
        elements.add(new Element(name, value(element, elementPath)));
      }
      return new JavaAnnotation(type, elements);
    }

    Value value(AnnotationValue proto, String path) {
      return switch (proto.getKindCase()) {
        case STRING -> new StringValue(proto.getString());
        case BOOL -> new BoolValue(proto.getBool());
        case INT -> new IntValue(proto.getInt());
        case LONG -> new LongValue(proto.getLong());
        case FLOAT -> {
          float f = proto.getFloat();
          if (!Float.isFinite(f)) {
            throw invalid(path, "a float must be finite, not " + f);
          }
          yield new FloatValue(f);
        }
        case DOUBLE -> {
          double d = proto.getDouble();
          if (!Double.isFinite(d)) {
            throw invalid(path, "a double must be finite, not " + d);
          }
          yield new DoubleValue(d);
        }
        case CHAR -> {
          String c = proto.getChar();
          if (c.length() != 1) {
            throw invalid(path, "a char must be exactly one UTF-16 code unit, not \"" + c + "\"");
          }
          yield new CharValue(c.charAt(0));
        }
        case CLASS -> new ClassLiteralValue(qualifiedType(proto.getClass_(), path));
        case ENUM -> enumValue(proto.getEnum(), child(path, "enum"));
        case ANNOTATION ->
            new NestedValue(annotation(proto.getAnnotation(), child(path, "annotation")));
        case ARRAY -> {
          List<Value> items = new ArrayList<>(proto.getArray().getValueCount());
          AnnotationValue.KindCase first = null;
          for (int i = 0; i < proto.getArray().getValueCount(); i++) {
            AnnotationValue item = proto.getArray().getValue(i);
            String itemPath = child(path, "item " + (i + 1));
            if (item.hasName()) {
              throw invalid(itemPath, "an array item cannot have a name");
            }
            if (item.hasArray()) {
              throw invalid(itemPath, "an array cannot hold an array");
            }
            items.add(value(item, itemPath));
            if (first == null) {
              first = item.getKindCase();
            } else if (item.getKindCase() != first) {
              throw invalid(
                  itemPath,
                  "the items of an array must all be of one kind, but item 1 is "
                      + kindName(first)
                      + " and item "
                      + (i + 1)
                      + " is "
                      + kindName(item.getKindCase()));
            }
          }
          yield new ArrayValue(items);
        }
        case KIND_NOT_SET -> throw invalid(path, "no value is set");
      };
    }

    private EnumValue enumValue(EnumConstant proto, String path) {
      if (proto.getType().isEmpty()) {
        throw invalid(path, "the enum constant has no type");
      }
      if (proto.getConstant().isEmpty()) {
        throw invalid(path, "the enum constant has no constant name");
      }
      TypeRef type = qualifiedType(proto.getType(), path);
      identifier(proto.getConstant(), "an enum constant", path);
      return new EnumValue(type, proto.getConstant());
    }

    /**
     * A canonical type name: a dotted chain of two or more Java identifiers, none a reserved word,
     * with no {@code $} (a nested type is written {@code Outer.Inner}, and {@code Outer$Inner}
     * would name a top-level type), and a last segment a type can have.
     */
    private TypeRef qualifiedType(String name, String path) {
      noIgnorableCharacter(name, "the type name", path);
      if (name.indexOf('$') >= 0) {
        throw invalid(
            path,
            "\""
                + name
                + "\" is not a canonical Java type name: '$' is not allowed; write a nested type as"
                + " Outer.Inner");
      }
      String[] segments = name.split("\\.", -1);
      if (segments.length < 2) {
        throw invalid(path, "\"" + name + "\" is not a fully-qualified Java type name");
      }
      for (String segment : segments) {
        if (!isIdentifier(segment)) {
          throw invalid(path, "\"" + name + "\" is not a fully-qualified Java type name");
        }
        if (JavaKeywords.isReserved(segment)) {
          throw invalid(
              path, "\"" + name + "\" is not usable: '" + segment + "' is a reserved word");
        }
      }
      String simpleName = segments[segments.length - 1];
      if (JavaKeywords.isRestrictedTypeName(simpleName)) {
        throw invalid(
            path, "\"" + name + "\" is not usable: a type cannot be named '" + simpleName + "'");
      }
      return TypeRef.of(name);
    }

    private void identifier(String name, String what, String path) {
      noIgnorableCharacter(name, what, path);
      if (!isIdentifier(name)) {
        throw invalid(path, what + " \"" + name + "\" is not a Java identifier");
      }
      if (JavaKeywords.isReserved(name)) {
        throw invalid(
            path, what + " \"" + name + "\" is not usable: '" + name + "' is a reserved word");
      }
    }

    /**
     * Rejects a character Java ignores in identifiers, such as a zero-width space or a
     * bidirectional control: two names that differ only by one are the same name to javac.
     */
    private void noIgnorableCharacter(String name, String what, String path) {
      name.codePoints()
          .filter(Character::isIdentifierIgnorable)
          .findFirst()
          .ifPresent(c -> {
            throw invalid(
                path,
                what
                    + " holds "
                    + String.format(Locale.ROOT, "U+%04X", c)
                    + ", which Java ignores in identifiers");
          });
    }

    private static boolean isIdentifier(String text) {
      return !text.isEmpty()
          && Character.isJavaIdentifierStart(text.codePointAt(0))
          && text.codePoints().skip(1).allMatch(Character::isJavaIdentifierPart);
    }

    /** The option-language name of a value kind, such as {@code a string}. */
    private static String kindName(AnnotationValue.KindCase kind) {
      String name = kind.name().toLowerCase(Locale.ROOT);
      return switch (kind) {
        case INT, ENUM, ANNOTATION, ARRAY -> "an " + name;
        case STRING, BOOL, LONG, FLOAT, DOUBLE, CHAR, CLASS -> "a " + name;
        case KIND_NOT_SET -> "no value";
      };
    }

    private static String child(String path, String segment) {
      return path.isEmpty() ? segment : path + " > " + segment;
    }

    private IllegalStateException invalid(String path, String reason) {
      return new IllegalStateException(owner + " is invalid at " + path + ": " + reason);
    }
  }
}
