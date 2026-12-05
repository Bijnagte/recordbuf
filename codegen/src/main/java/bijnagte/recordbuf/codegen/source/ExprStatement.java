package bijnagte.recordbuf.codegen.source;

/**
 * An expression statement: {@code expr;}. As the only statement of a switch arm it renders
 * unbraced.
 *
 * <pre>{@code
 * J.expr("@N0.add(@E1)", "items", value);
 * }</pre>
 *
 * @param expr the expression
 */
public record ExprStatement(Formattable expr) implements Element {}
