/**
 * The source DSL: the nodes of a generated Java file and the {@link
 * bijnagte.recordbuf.codegen.source.J} facade that builds them. Start from {@code J.}: it has one
 * factory per node, grouped as declarations, members, statements, expressions, annotations, docs,
 * the unchecked-template escape and the file. {@link bijnagte.recordbuf.codegen.source.TypeRef} is
 * a value built with its own factories, not through {@code J}.
 *
 * <p>Templates use typed placeholders ({@code @T0} type, {@code @N0} name, {@code @S0} string
 * literal, {@code @L0} literal value, {@code @E0} sub-expression), checked when the node is built;
 * see {@link bijnagte.recordbuf.codegen.source.RawExpr}. {@link
 * bijnagte.recordbuf.codegen.SourceRenderer} renders a {@link
 * bijnagte.recordbuf.codegen.source.JavaFile} to source.
 *
 * <p>The package is null-marked: everything is non-null unless annotated {@code @Nullable}, such as
 * the absent return value of a bare {@code return;} or the missing type of a {@code var} local.
 */
@NullMarked
package bijnagte.recordbuf.codegen.source;

import org.jspecify.annotations.NullMarked;
