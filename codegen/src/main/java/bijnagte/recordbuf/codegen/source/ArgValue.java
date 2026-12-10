package bijnagte.recordbuf.codegen.source;

import java.util.List;

/**
 * One value of an {@link Arg}: a {@link Str} string literal, rendered quoted and escaped; a {@link
 * Ref} type reference, rendered as the type's resolved name plus a suffix such as {@code .class},
 * with the type imported through the file's type collector; a {@link Lit} verbatim literal such as
 * {@code 32}; an {@link Expr} sub-expression whose own types are imported; an {@link Array} of
 * values, always braced; or a {@link Nested} annotation, rendered like a top-level one.
 *
 * <pre>{@code
 * J.str("all");
 * J.classLit(serializerType);
 * J.constRef(includeType, "NON_NULL");
 * J.lit("32");
 * J.arrayValue(J.str("a"), J.str("b"));
 * J.annotationValue(J.annotation(fieldSetType, J.arg(null, "id")));
 * }</pre>
 */
public sealed interface ArgValue
    permits ArgValue.Str,
        ArgValue.Ref,
        ArgValue.Lit,
        ArgValue.Expr,
        ArgValue.Array,
        ArgValue.Nested {

  /**
   * A string-literal value; the renderer owns the quoting and escapes backslashes, quotes and
   * control characters ({@link StringLiteral#escape(String)}).
   *
   * @param text the literal text
   */
  record Str(String text) implements ArgValue {}

  /**
   * A type-reference value: the {@code ref} resolved through the file's type collector at render
   * time, with {@code suffix} appended to the resolved name (a blank suffix renders the bare name;
   * {@code .class} renders a class literal).
   *
   * @param ref the type reference
   * @param suffix the text appended to the resolved name (no leading space; typically blank or
   *     {@code .class})
   */
  record Ref(TypeRef ref, String suffix) implements ArgValue {}

  /**
   * A verbatim literal value (for example {@code 32} or {@code -1L}); rendered exactly as given, so
   * the caller owns its validity.
   *
   * @param text the literal source text
   */
  record Lit(String text) implements ArgValue {}

  /**
   * A sub-expression value, rendered by its own template: the way to write text that mixes verbatim
   * source with type references, such as a nested annotation. The expression's {@link
   * Formattable#referencedTypes()} are imported through the file's type collector.
   *
   * @param expr the expression
   */
  record Expr(Formattable expr) implements ArgValue {}

  /**
   * An array value: renders {@code {a, b}} with braces whatever its length, so {@code {}} when
   * empty. Java has no array of arrays as an annotation element, so an element may not itself be an
   * array.
   *
   * @param values the elements, in order
   */
  record Array(List<ArgValue> values) implements ArgValue {
    /**
     * Copies the elements and rejects a nested array.
     *
     * @throws IllegalArgumentException if an element is an {@link Array}
     */
    public Array {
      values = List.copyOf(values);
      for (ArgValue v : values) {
        if (v instanceof Array) {
          throw new IllegalArgumentException("an annotation array cannot hold an array: " + v);
        }
      }
    }
  }

  /**
   * A nested-annotation value: renders exactly like a top-level annotation, with its type and its
   * arguments' types imported through the file's type collector.
   *
   * @param annotation the nested annotation
   */
  record Nested(Annotation annotation) implements ArgValue {}
}
