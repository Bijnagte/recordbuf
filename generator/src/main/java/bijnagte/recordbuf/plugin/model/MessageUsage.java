package bijnagte.recordbuf.plugin.model;

/**
 * The per-message {@code recordbuf.usage} option: whether clients send a message, receive it, or
 * both.
 *
 * <p>{@link #DEFAULT} is undeclared (the option is absent or {@code RECORDBUF_USAGE_DEFAULT}): the
 * message is an output type only, unless an input root reaches it, and then it is both. {@link
 * #OUTPUT} forbids input use. {@link #INPUT} is an input type only, with no regular type. {@link
 * #BOTH} is both. The GraphQL and JSON Schema bridges read it.
 */
public enum MessageUsage {

  /** No usage declared: output only unless an input root reaches the message, then both. */
  DEFAULT,
  /** The message is an output type and is never used as an input. */
  OUTPUT,
  /** The message is an input type only; no regular type is emitted. */
  INPUT,
  /** The message is both an output type and an input type. */
  BOTH
}
