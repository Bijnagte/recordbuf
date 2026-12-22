package bijnagte.recordbuf.benchmarks;

import com.google.protobuf.AbstractMessage;
import com.google.protobuf.Message;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.ArrayList;
import java.util.List;

/**
 * Forgets the serialized sizes a protobuf-java message tree has stored, so that encoding a reused
 * instance does the size pass again, as encoding a newly built message does. The generated
 * recordbuf codec stores nothing on the record and always does that pass.
 */
final class ProtoSizeCache {

  private static final VarHandle SIZE = sizeHandle();

  private final AbstractMessage[] messages;

  ProtoSizeCache(Message root) {
    List<AbstractMessage> found = new ArrayList<>();
    collect(root, found);
    messages = found.toArray(AbstractMessage[]::new);
  }

  void clear() {
    for (AbstractMessage message : messages) {
      SIZE.set(message, -1);
    }
  }

  private static void collect(Object value, List<AbstractMessage> found) {
    if (value instanceof AbstractMessage message) {
      found.add(message);
      message.getAllFields().values().forEach(v -> collect(v, found));
    } else if (value instanceof List<?> list) {
      list.forEach(v -> collect(v, found));
    }
  }

  private static VarHandle sizeHandle() {
    try {
      return MethodHandles.privateLookupIn(AbstractMessage.class, MethodHandles.lookup())
          .findVarHandle(AbstractMessage.class, "memoizedSize", int.class);
    } catch (ReflectiveOperationException e) {
      throw new ExceptionInInitializerError(e);
    }
  }
}
