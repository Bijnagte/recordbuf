package bijnagte.recordbuf.codegen.source;

import bijnagte.recordbuf.codegen.SourceRenderer;

/**
 * A statement in a method, constructor, lambda or {@code static {}} body. A body is a {@code
 * List<Element>}; the {@link SourceRenderer} owns the braces, line breaks and switch-arm layout.
 * The set is closed: each permitted node is one rendered statement form, built through {@link J}.
 *
 * <pre>{@code
 * List<Element> body = List.of(J.var("n", "@N0.size()", "items"), J.ret("n"));
 * }</pre>
 */
public sealed interface Element
    permits Return,
        Throw,
        ExprStatement,
        LocalVar,
        Comment,
        If,
        While,
        For,
        Switch,
        Try,
        Break,
        BlankLine {}
