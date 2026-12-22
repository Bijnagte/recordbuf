package bijnagte.recordbuf.runtime;

import com.google.protobuf.CodedInputStream;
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

  /** One message's decode body: it reads fields until the end of the input's current limit. */
  @FunctionalInterface
  public interface Body<T> {
    T decode(CodedInputStream in) throws IOException;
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
      return top(() -> body.decode(CodedInputStream.newInstance(inBytes)));
    }

    State state = CURRENT.get();
    enter(state, inBytes.length);
    try {
      return body.decode(CodedInputStream.newInstance(inBytes));
    } finally {
      state.depth--;
    }
  }

  /**
   * Like {@link #decode(byte[], Body)} for a nested message that is next on {@code in} as a length
   * and that many bytes: {@code body} reads it in place, so nothing is copied.
   *
   * @throws InvalidProtocolBufferException when the length is invalid, or nesting exceeds a limit
   */
  public static <T> T nested(CodedInputStream in, Body<T> body) throws IOException {
    if (!CURRENT.isBound()) {
      return top(() -> nested(in, body));
    }

    int length = in.readRawVarint32();
    int limit = in.pushLimit(length);
    State state = CURRENT.get();
    try {
      enter(state, length);
      try {
        return body.decode(in);
      } finally {
        state.depth--;
      }
    } finally {
      leave(in, limit);
    }
  }

  /**
   * Reads a length-delimited region of {@code in} in place without counting a nesting level, for a
   * map entry: protobuf-java counts only the value message.
   */
  public static <T> T delimited(CodedInputStream in, Body<T> body) throws IOException {
    int limit = in.pushLimit(in.readRawVarint32());
    try {
      return body.decode(in);
    } finally {
      leave(in, limit);
    }
  }

  private static <T> T top(ScopedValue.CallableOp<T, IOException> operation) throws IOException {
    State top = new State(DecodeLimits.CURRENT.orElse(DecodeLimits.defaults()));
    return ScopedValue.where(CURRENT, top).call(operation);
  }

  /** Skips what the body left of its region (it stops at a zero tag) and restores the limit. */
  private static void leave(CodedInputStream in, int limit) throws IOException {
    in.skipRawBytes(in.getBytesUntilLimit());
    in.popLimit(limit);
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
