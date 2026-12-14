package bijnagte.recordbuf.avro.wrapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.avro.Schema;
import org.apache.avro.io.Encoder;
import org.apache.avro.io.ResolvingDecoder;
import org.apache.avro.specific.SpecificData;
import org.jspecify.annotations.Nullable;

/** Test wrapper: what a generated {@code XAvro} class looks like over {@link Point}. */
public final class PointWrapper extends RecordWrapper<Point, Point.Builder> {

  static final Schema SCHEMA =
      new Schema.Parser()
          .parse(
              "{\"type\":\"record\",\"name\":\"PointWrapper\","
                  + "\"namespace\":\"bijnagte.recordbuf.avro.wrapper\",\"fields\":["
                  + "{\"name\":\"x\",\"type\":\"int\"},"
                  + "{\"name\":\"tags\",\"type\":{\"type\":\"array\",\"items\":\"string\"}},"
                  + "{\"name\":\"label\",\"type\":[\"null\",\"string\"]}]}");

  static final SpecificData MODEL = customCodersModel();

  private static SpecificData customCodersModel() {
    // A subclass, because Avro's fast reader serves a plain SpecificData and bypasses customDecode.
    SpecificData model = new SpecificData() {};
    model.setCustomCoders(true);
    return model;
  }

  public PointWrapper() {}

  static PointWrapper of(Point point) {
    PointWrapper wrapper = new PointWrapper();
    wrapper.hold(point);
    return wrapper;
  }

  @Override
  public Schema getSchema() {
    return SCHEMA;
  }

  @Override
  public SpecificData getSpecificData() {
    return MODEL;
  }

  @Override
  protected Point.Builder createBuilder() {
    return Point.builder();
  }

  @Override
  protected Point.Builder createBuilder(Point from) {
    return from.toBuilder();
  }

  @Override
  protected Point build(Point.Builder builder) {
    return builder.build();
  }

  @Override
  public @Nullable Object get(int field) {
    Point point = recordOrNull();
    if (point == null) {
      return null;
    }
    return switch (field) {
      case 0 -> point.x();
      case 1 -> WrapperValues.copyList(point.tags(), SCHEMA.getField("tags").schema());
      case 2 -> point.label();
      default -> throw new IndexOutOfBoundsException(field);
    };
  }

  @Override
  public void put(int field, @Nullable Object value) {
    Point.Builder b = builder();
    switch (field) {
      case 0 -> b.x = (Integer) Objects.requireNonNull(value);
      case 1 -> b.tags = WrapperValues.list(Objects.requireNonNull(value), WrapperValues::string);
      case 2 -> b.label = value == null ? null : WrapperValues.string(value);
      default -> throw new IndexOutOfBoundsException(field);
    }
  }

  @Override
  public void customEncode(Encoder out) throws IOException {
    Point point = record();
    out.writeInt(point.x());
    out.writeArrayStart();
    out.setItemCount(point.tags().size());
    for (String tag : point.tags()) {
      out.startItem();
      out.writeString(tag);
    }
    out.writeArrayEnd();
    String label = point.label();
    if (label == null) {
      out.writeIndex(0);
      out.writeNull();
    } else {
      out.writeIndex(1);
      out.writeString(label);
    }
  }

  @Override
  public void customDecode(ResolvingDecoder in) throws IOException {
    Point.Builder b = decodeBuilder();
    Schema.Field[] order = in.readFieldOrderIfDiff();
    if (order == null) {
      b.x = in.readInt();
      b.tags = readTags(in);
      b.label = readLabel(in);
      return;
    }
    for (Schema.Field field : order) {
      switch (field.pos()) {
        case 0 -> b.x = in.readInt();
        case 1 -> b.tags = readTags(in);
        case 2 -> b.label = readLabel(in);
        default -> throw new IndexOutOfBoundsException(field.pos());
      }
    }
  }

  private static @Nullable String readLabel(ResolvingDecoder in) throws IOException {
    return WrapperWire.readNullFirstBranch(in) ? in.readString() : null;
  }

  private static List<String> readTags(ResolvingDecoder in) throws IOException {
    List<String> tags = new ArrayList<>();
    for (long n = in.readArrayStart(); n > 0; n = in.arrayNext()) {
      for (long i = 0; i < n; i++) {
        tags.add(in.readString());
      }
    }
    return tags;
  }
}
