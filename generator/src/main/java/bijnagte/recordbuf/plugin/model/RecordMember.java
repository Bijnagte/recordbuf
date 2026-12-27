package bijnagte.recordbuf.plugin.model;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Something the record of a message exposes under a name of its own: a field, a view it flattens or
 * a oneof, of the message itself or of a view below it.
 *
 * <p>{@link #of} is the one place that walks flattened views. What a record has, in Java, JSON or
 * GraphQL, is a question about this list, so that its answers agree.
 */
public sealed interface RecordMember {

  /** The message that declares it: the record's own, or a view below it. */
  Message owner();

  /** Whether a view that may be absent is on the way to it, a {@link View} itself included. */
  boolean nullable();

  /** A field that is no flattened view. */
  record Leaf(Message owner, Field field, boolean nullable) implements RecordMember {}

  /** A field that flattens {@code view}, whose members follow it. */
  record View(Message owner, Field field, Message view, boolean nullable) implements RecordMember {}

  /** A oneof. */
  record Choice(Message owner, Oneof oneof, boolean nullable) implements RecordMember {}

  /**
   * The members of {@code m}: its fields in order, each view followed by its own members, then its
   * oneofs.
   */
  static List<RecordMember> of(Message m) {
    List<RecordMember> out = new ArrayList<>();
    add(m, false, out);
    return out;
  }

  /** The members of {@code m} of one kind. */
  static <T extends RecordMember> Stream<T> of(Message m, Class<T> kind) {
    return of(m).stream().filter(kind::isInstance).map(kind::cast);
  }

  private static void add(Message m, boolean nullable, List<RecordMember> out) {
    for (Field f : m.fields()) {
      FlattenedView flattened = f.flattened();
      if (flattened == null) {
        out.add(new Leaf(m, f, nullable));
      } else {
        boolean absent = nullable || !flattened.required();
        out.add(new View(m, f, flattened.view(), absent));
        add(flattened.view(), absent, out);
      }
    }
    for (Oneof oneof : m.oneofs()) {
      out.add(new Choice(m, oneof, nullable));
    }
  }
}
