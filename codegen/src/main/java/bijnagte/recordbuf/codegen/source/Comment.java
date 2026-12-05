package bijnagte.recordbuf.codegen.source;

/**
 * A line comment: {@code // text}, with the text rendered as given.
 *
 * <pre>{@code
 * J.comment("unknown fields are kept");
 * }</pre>
 *
 * @param text the comment text
 */
public record Comment(String text) implements Element {}
