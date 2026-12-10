package bijnagte.recordbuf.codegen.source;

/**
 * One value of an {@link Arg}: a {@link Str} string literal, rendered quoted and escaped; a {@link
 * Ref} type reference, rendered as the type's resolved name plus a suffix such as {@code .class},
 * with the type imported through the file's type collector; a {@link Lit} verbatim literal such as
 * {@code 32}; or an {@link Expr} sub-expression whose own types are imported, such as a nested
 * annotation.
 *
 * <pre>{@code
 * J.str("all");
 * J.classLit(serializerType);
 * J.constRef(includeType, "NON_NULL");
 * J.lit("32");
 * }</pre>
 */
public sealed interface ArgValue permits ArgValue.Str, ArgValue.Ref, ArgValue.Lit, ArgValue.Expr {

  /**
   * A string-literal value; the renderer owns the quoting and escapes backslashes, quotes and line
   * breaks.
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
}
