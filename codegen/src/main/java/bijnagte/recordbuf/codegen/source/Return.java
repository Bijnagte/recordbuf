package bijnagte.recordbuf.codegen.source;

/**
 * A {@code return expr;} statement, or a bare {@code return;} when {@code expr} is {@code null}.
 *
 * <pre>{@code
 * J.ret("@T0.of(@N1)", listType, "items");
 * }</pre>
 *
 * @param expr the returned value, or {@code null}
 */
public record Return(RawExpr expr) implements Element {}
