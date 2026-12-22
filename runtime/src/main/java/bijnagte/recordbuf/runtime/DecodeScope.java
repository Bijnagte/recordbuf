package bijnagte.recordbuf.runtime;

import com.google.protobuf.InvalidProtocolBufferException;
import java.io.IOException;

/**
 * Bounds one binary decode of a generated codec by nesting depth and cumulative nested bytes. A
 * generated {@code decode(byte[])} routes through {@link #decode(byte[], Body)}: the outermost call
 * binds fresh state; a call made while that state is bound is a nested decode, which is checked
 * against the limits and counts one level deeper until it returns or throws. The binding is scoped,
 * so the next top-level decode on the thread starts at depth zero.
 */
public final class DecodeScope {

  /** One message level's decode body, given that level's wire bytes. */
  @FunctionalInterface
  public interface Body<T> {
    T decode(byte[] inBytes) throws IOException;
  }

  /**
   * The current level and the limits in force for one top-level decode. One instance serves the
   * whole decode: a nested level raises {@code depth} and lowers it again on the way out, so
   * entering a level allocates nothing. {@code spentBytes} is the total every nested level draws
   * from.
   */
  private static final class State {
    private final DecodeLimits limits;
    private int depth;
    private long spentBytes;

    private State(DecodeLimits limits) {
      this.limits = limits;
    }
  }

  private static final ScopedValue<State> CURRENT = ScopedValue.newInstance();

  private DecodeScope() {}

  /**
   * Runs {@code body} over {@code inBytes} as one message level. Top level: the limits come from
   * {@link DecodeLimits#CURRENT} (or {@link DecodeLimits#defaults()} when unbound). Nested: the
   * level is checked against the depth limit and {@code inBytes.length} is charged to the shared
   * budget, so a payload that exactly reaches the cap passes and one byte over throws.
   *
   * @throws InvalidProtocolBufferException when nesting exceeds the depth limit or cumulative
   *     nested bytes exceed the size limit
   */
  public static <T> T decode(byte[] inBytes, Body<T> body) throws IOException {
    if (!CURRENT.isBound()) {
      State top = new State(DecodeLimits.CURRENT.orElse(DecodeLimits.defaults()));
      return ScopedValue.where(CURRENT, top).call(() -> body.decode(inBytes));
    }

    State state = CURRENT.get();
    enter(state, inBytes.length);
    try {
      return body.decode(inBytes);
    } finally {
      state.depth--;
    }
  }

  /** Enters one nested level of {@code length} bytes, or throws when it passes a limit. */
  private static void enter(State state, int length) throws InvalidProtocolBufferException {
    if (state.depth >= state.limits.maxDepth()) {
      throw new InvalidProtocolBufferException(
          "recursion depth exceeds the decode limit of " + state.limits.maxDepth());
    }
    if (length > state.limits.maxTotalBytes() - state.spentBytes) {
      throw new InvalidProtocolBufferException(
          "nested decode bytes exceed the decode limit of " + state.limits.maxTotalBytes());
    }
    state.spentBytes += length;
    state.depth++;
  }

  /** The depth of the level bound on this thread, or -1 outside any decode. Tests read it. */
  static int currentDepth() {
    return CURRENT.isBound() ? CURRENT.get().depth : -1;
  }
}
