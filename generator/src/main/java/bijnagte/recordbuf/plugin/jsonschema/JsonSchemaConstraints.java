package bijnagte.recordbuf.plugin.jsonschema;

import bijnagte.recordbuf.plugin.model.Constraints;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Maps {@code (recordbuf.constraints)} to JSON Schema keywords.
 *
 * <p>Only constraints with a faithful equivalent are written. {@code past}, {@code future} and
 * {@code valid} have none (the first two depend on the clock, the last on another type's
 * constraints), and a {@code pattern} with flags, or one that uses Java regex syntax ECMA-262
 * lacks, is dropped too: the record's Jakarta validation stays authoritative for those.
 */
final class JsonSchemaConstraints {

  /**
   * Regex constructs a Java pattern may use that an ECMA-262 engine reads differently or not at
   * all.
   */
  private static final List<String> JAVA_ONLY_SEQUENCES =
      List.of(
          "(?>", "(?i", "(?s", "(?m", "(?x", "(?u", "(?d", "(?-", "\\A", "\\Z", "\\z", "\\G", "\\Q",
          "\\E", "\\h", "\\H", "\\R", "\\X", "\\p", "\\P", "\\N", "\\b{", "&&", "[[", "*+", "++",
          "?+", "}+");

  /** Lookaround and non-capturing groups both start {@code (?}; these are the ones ECMA-262 has. */
  private static final Set<String> ECMA_GROUPS = Set.of("(?:", "(?=", "(?!", "(?<=", "(?<!");

  private JsonSchemaConstraints() {}

  /** Whether {@code constraints} make the field a required property that cannot be null. */
  static boolean requiresValue(@Nullable Constraints constraints) {
    return constraints != null
        && (constraints.notNull() || constraints.notBlank() || constraints.notEmpty());
  }

  /**
   * Adds the keywords for a singular string value: {@code size}, {@code not_blank}, {@code
   * not_empty}, {@code pattern} and {@code email}.
   */
  static void applyToString(@Nullable Constraints c, ObjectNode schema) {
    if (c == null) {
      return;
    }
    long minLength = c.notBlank() || c.notEmpty() ? 1 : 0;
    if (c.sizeMin() != null) {
      minLength = Math.max(minLength, c.sizeMin());
    }
    if (minLength > 0) {
      schema.put("minLength", minLength);
    }
    if (c.sizeMax() != null) {
      schema.put("maxLength", c.sizeMax());
    }
    String pattern = c.pattern() != null ? anchored(c.pattern(), c) : null;
    if (c.notBlank()) {
      if (pattern == null) {
        schema.put("pattern", "\\S");
      } else {
        schema.put("pattern", pattern);
        pattern = null;
        ArrayNode allOf = schema.putArray("allOf");
        allOf.addObject().put("pattern", "\\S");
      }
    }
    if (pattern != null) {
      schema.put("pattern", pattern);
    }
    if (c.email()) {
      schema.put("format", "email");
    }
  }

  /** Adds the keywords for a singular integer or floating-point value. */
  static void applyToNumber(
      @Nullable Constraints c,
      ObjectNode schema,
      @Nullable Long impliedMin,
      @Nullable Long impliedMax) {
    Long min = impliedMin;
    Long max = impliedMax;
    if (c != null) {
      if (c.min() != null) {
        min = min == null ? c.min() : Math.max(min, c.min());
      }
      if (c.max() != null) {
        max = max == null ? c.max() : Math.min(max, c.max());
      }
    }
    if (min != null) {
      schema.put("minimum", min);
    }
    if (max != null) {
      schema.put("maximum", max);
    }
    if (c != null && c.positive()) {
      schema.put("exclusiveMinimum", 0);
    }
  }

  /**
   * Adds {@code minItems}, {@code maxItems} and {@code uniqueItems} for a repeated field's array.
   */
  static void applyToList(@Nullable Constraints c, ObjectNode schema) {
    if (c == null) {
      return;
    }
    long min = c.notEmpty() ? 1 : 0;
    if (c.sizeMin() != null) {
      min = Math.max(min, c.sizeMin());
    }
    if (min > 0) {
      schema.put("minItems", min);
    }
    if (c.sizeMax() != null) {
      schema.put("maxItems", c.sizeMax());
    }
    if (c.uniqueItems()) {
      schema.put("uniqueItems", true);
    }
  }

  /** Adds {@code minProperties}/{@code maxProperties} for a map field's object. */
  static void applyToMap(@Nullable Constraints c, ObjectNode schema) {
    if (c == null) {
      return;
    }
    long min = c.notEmpty() ? 1 : 0;
    if (c.sizeMin() != null) {
      min = Math.max(min, c.sizeMin());
    }
    if (min > 0) {
      schema.put("minProperties", min);
    }
    if (c.sizeMax() != null) {
      schema.put("maxProperties", c.sizeMax());
    }
  }

  /**
   * The ECMA-262 pattern for a Jakarta {@code @Pattern}, or {@code null} when it has none: Jakarta
   * matches the whole value while JSON Schema searches it, so a compatible pattern is wrapped in
   * {@code ^(?:...)$}.
   */
  private static @Nullable String anchored(String regexp, Constraints c) {
    if (!c.patternFlags().isEmpty() || !isEcmaCompatible(regexp)) {
      return null;
    }
    return "^(?:" + regexp + ")$";
  }

  /** A conservative screen: whether {@code regexp} reads the same in Java and in ECMA-262. */
  static boolean isEcmaCompatible(String regexp) {
    for (String seq : JAVA_ONLY_SEQUENCES) {
      if (regexp.contains(seq)) {
        return false;
      }
    }
    for (int i = regexp.indexOf("(?"); i >= 0; i = regexp.indexOf("(?", i + 2)) {
      boolean known = false;
      for (String group : ECMA_GROUPS) {
        if (regexp.startsWith(group, i)) {
          known = true;
          break;
        }
      }
      // A named group, (?<name>...), exists in both dialects.
      if (!known && !isNamedGroup(regexp, i)) {
        return false;
      }
    }
    return true;
  }

  private static boolean isNamedGroup(String regexp, int at) {
    return regexp.startsWith("(?<", at)
        && at + 3 < regexp.length()
        && regexp.charAt(at + 3) != '='
        && regexp.charAt(at + 3) != '!';
  }
}
