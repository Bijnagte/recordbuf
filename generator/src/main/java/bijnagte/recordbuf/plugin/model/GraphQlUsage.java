package bijnagte.recordbuf.plugin.model;

/**
 * The per-message {@code recordbuf.graphql_usage} option: how the GraphQL bridge uses a message.
 *
 * <p>{@link #DEFAULT} is undeclared (the option is absent or {@code RECORDBUF_GRAPHQL_DEFAULT}):
 * the message is an output type only, unless a GraphQL input root reaches it, and then it is both.
 * {@link #OUTPUT} forbids input use. {@link #INPUT} is an input type only, with no regular type.
 * {@link #BOTH} is both. Only the GraphQL bridge reads it.
 *
 * <p>Reads from the message options' unknown-field varint at tag 50019 (a resolved extension lands
 * there) or an uninterpreted option by name (the only path for a hand-constructed descriptor).
 */
public enum GraphQlUsage {

  /** No usage declared: output only unless an input root reaches the message, then both. */
  DEFAULT,
  /** The message is an output type and is never used as an input. */
  OUTPUT,
  /** The message is an input type only; no regular type is emitted. */
  INPUT,
  /** The message is both an output type and an input type. */
  BOTH
}
