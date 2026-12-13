package bijnagte.recordbuf.avro.wrapper;

import java.util.List;
import org.jspecify.annotations.Nullable;

/** Test model: a record with a builder, the shape a generated recordbuf record has. */
record Point(int x, List<String> tags, @Nullable String label) {

  static final Point DEFAULT = new Point(0, List.of(), null);

  static Builder builder() {
    return new Builder();
  }

  Builder toBuilder() {
    Builder builder = new Builder();
    builder.x = x;
    builder.tags = tags;
    builder.label = label;
    return builder;
  }

  /** The record's builder; its fields are read directly by the test wrapper. */
  static final class Builder {
    int x;
    List<String> tags = List.of();
    @Nullable String label;

    Point build() {
      return new Point(x, List.copyOf(tags), label);
    }
  }
}
