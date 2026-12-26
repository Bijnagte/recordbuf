package bijnagte.recordbuf.fixture.golden.format;

import java.util.Arrays;

/** Finds the generated type of a message from one of its values. */
public final class MessageTypes {

  private MessageTypes() {}

  /**
   * The type that has the codec, the {@code Interop} and the Avro wrapper of {@code record}'s
   * message: its class, or the interface when the message is sealed.
   */
  public static Class<?> of(Object record) {
    return of(record.getClass());
  }

  /** As {@link #of(Object)}, for the class of a value. */
  public static Class<?> of(Class<?> record) {
    for (Class<?> type : record.getInterfaces()) {
      // The interface of a oneof, which a member's record implements, has no builder.
      if (type.isSealed()
          && Arrays.stream(type.getDeclaredClasses())
              .anyMatch(nested -> nested.getSimpleName().equals("Builder"))) {
        return type;
      }
    }
    return record;
  }
}
