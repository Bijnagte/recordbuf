package bijnagte.recordbuf.codegen.source;

/**
 * A {@code throw expr;} statement.
 *
 * <pre>{@code
 * J.throwing("new @T0(@S1)", exceptionType, "unknown tag");
 * }</pre>
 *
 * @param expr the thrown value
 */
public record Throw(RawExpr expr) implements Element {}
