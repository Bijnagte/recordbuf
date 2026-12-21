package bijnagte.recordbuf.fixture.view;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.view.rec.Audit;
import bijnagte.recordbuf.fixture.view.rec.Gadget;
import bijnagte.recordbuf.fixture.view.rec.Item;
import bijnagte.recordbuf.fixture.view.rec.ItemData;
import bijnagte.recordbuf.fixture.view.rec.ItemId;
import bijnagte.recordbuf.fixture.view.rec.ItemMetadata;
import bijnagte.recordbuf.fixture.view.rec.Line;
import bijnagte.recordbuf.fixture.view.rec.LineId;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/**
 * The golden cases of family {@code view}: composites of {@code view.proto} that flatten views, and
 * views on their own. Every message carries {@code (recordbuf.protobuf_java)}, so each case has all
 * five goldens. Protobuf binary, proto3 JSON and Avro keep each view nested; the Jackson golden is
 * flat, its view leaves properties of the composite.
 *
 * <ul>
 *   <li>{@code item-full}: an {@link Item} with its required {@code itemId} and {@code data} views
 *       (a UUID leaf, and a oneof set to its {@link Gadget} member), its nullable {@code metadata}
 *       view (a Timestamp leaf) and its direct {@code note};
 *   <li>{@code item-metadata-absent}: the nullable view absent, the oneof set to its scalar member;
 *   <li>{@code item-metadata-empty}: the nullable view present but empty, which protobuf binary,
 *       proto3 JSON and Avro keep present. Its leaves have no presence, so Jackson writes their
 *       defaults flat and reads the view back present too;
 *   <li>{@code item-id-empty}: the required id view present but empty. Its UUID leaf has presence,
 *       so Jackson writes no property for it; a required view is always built on read, so the
 *       Jackson golden reads back the empty view;
 *   <li>{@code item-unknown-in-view}: an item decoded from bytes with an unknown field inside its
 *       {@code data} view and one on the item itself. Each record keeps its own; protobuf binary
 *       and Avro carry both, while Jackson and proto3 JSON drop them;
 *   <li>{@code line-full} and {@code line-audit-absent}: a {@link Line}, which flattens the nested
 *       view {@link LineId} (itself flattening {@link ItemId}) and the cross-file view {@link
 *       Audit}, declared in {@code view_far.proto};
 *   <li>{@code line-audit-empty}: the nullable {@link Audit} present but empty. Protobuf binary,
 *       proto3 JSON and Avro keep it present. Its leaves have presence, so Jackson writes none of
 *       them, and a view with no flat property reads back as absent: the Jackson golden
 *       deserializes to the line without it;
 *   <li>{@code line-item-id-empty}: the required {@link ItemId} inside the required nested view
 *       {@link LineId} present but empty, which Jackson likewise reads back empty;
 *   <li>{@code line-id} and {@code audit}: the nested view and the cross-file view records alone.
 * </ul>
 */
public final class ViewCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "view";

  /** The UUID leaf of every case's {@link ItemId}. */
  public static final UUID ITEM_UUID = UUID.fromString("6f1c2a4e-8b3d-4e5f-9a10-112233445566");

  /** The field number of the unknown varint inside the {@code data} view. */
  public static final int UNKNOWN_IN_VIEW_FIELD = 99;

  /** The field number of the unknown string on the item itself. */
  public static final int UNKNOWN_IN_ITEM_FIELD = 98;

  @Override
  public List<GoldenCase> cases() {
    Item unknownInView = itemWithUnknownFields();
    return List.of(
        build(jacksonLossless(FAMILY, "item-full", itemFull())),
        build(jacksonLossless(FAMILY, "item-metadata-absent", itemMetadataAbsent())),
        build(jacksonLossless(FAMILY, "item-metadata-empty", itemMetadataEmpty())),
        build(jacksonLossless(FAMILY, "item-id-empty", itemIdEmpty())),
        build(
            jacksonExpectedAfterTrip(FAMILY, "item-unknown-in-view", unknownInView, itemKnownPart())
                .expectedAfterTrip(proto3Json, itemKnownPart())),
        build(jacksonLossless(FAMILY, "line-full", lineFull())),
        build(
            jacksonLossless(
                FAMILY, "line-audit-absent", lineFull().toBuilder().audit(null).build())),
        build(
            jacksonExpectedAfterTrip(
                FAMILY,
                "line-audit-empty",
                lineAuditEmpty(),
                lineFull().toBuilder().audit(null).build())),
        build(jacksonLossless(FAMILY, "line-item-id-empty", lineItemIdEmpty())),
        build(jacksonLossless(FAMILY, "line-id", lineId())),
        build(jacksonLossless(FAMILY, "audit", audit())));
  }

  /** The id view every item case holds. */
  public static ItemId itemId() {
    return ItemId.builder().id(ITEM_UUID).build();
  }

  /** The data view of {@code item-full}: its oneof set to the {@link Gadget} member. */
  public static ItemData gadgetData() {
    return ItemData.builder()
        .name("widget")
        .quantity(3)
        .kind(Gadget.builder().model("G-1").build())
        .build();
  }

  /** The metadata view of {@code item-full}. */
  public static ItemMetadata metadata() {
    return ItemMetadata.builder()
        .addedAt(Instant.parse("2024-05-06T07:08:09.123Z"))
        .revision(7)
        .build();
  }

  /** Every view and the direct field set. */
  public static Item itemFull() {
    return Item.builder()
        .itemId(itemId())
        .data(gadgetData())
        .metadata(metadata())
        .note("first")
        .build();
  }

  /** The nullable metadata view absent; the oneof set to its scalar member. */
  public static Item itemMetadataAbsent() {
    return Item.builder()
        .itemId(itemId())
        .data(
            ItemData.builder()
                .name("bolt")
                .quantity(12)
                .kind(new ItemData.Kind.SkuValue("SKU-9"))
                .build())
        .build();
  }

  /** The nullable metadata view present with every leaf at its default. */
  public static Item itemMetadataEmpty() {
    return Item.builder()
        .itemId(itemId())
        .data(ItemData.builder().name("nut").build())
        .metadata(ItemMetadata.builder().build())
        .build();
  }

  /** The required id view present with its UUID leaf unset. */
  public static Item itemIdEmpty() {
    return Item.builder()
        .itemId(ItemId.builder().build())
        .data(ItemData.builder().name("pin").build())
        .build();
  }

  /** The known part of {@code item-unknown-in-view}: what the formats without carriers keep. */
  public static Item itemKnownPart() {
    return Item.builder()
        .itemId(itemId())
        .data(ItemData.builder().name("washer").build())
        .note("kept")
        .build();
  }

  /**
   * {@link #itemKnownPart()} decoded from bytes whose {@code data} view carries the unknown varint
   * {@link #UNKNOWN_IN_VIEW_FIELD} and whose item carries the unknown string {@link
   * #UNKNOWN_IN_ITEM_FIELD}.
   */
  public static Item itemWithUnknownFields() {
    Item known = itemKnownPart();
    try {
      byte[] data =
          append(Wire.encode(known.data()), out -> out.writeUInt64(UNKNOWN_IN_VIEW_FIELD, 5L));
      byte[] item =
          append(
              new byte[0],
              out -> {
                out.writeByteArray(1, Wire.encodeUnchecked(known.itemId()));
                out.writeByteArray(2, data);
                out.writeString(4, known.note());
                out.writeString(UNKNOWN_IN_ITEM_FIELD, "later");
              });
      return Wire.decode(Item.class, item);
    } catch (Exception e) {
      throw new UncheckedIOException(new IOException(e));
    }
  }

  /** Wire access that prefers the record codec and falls back to {@code Interop} in native mode. */
  private static final class Wire {
    private Wire() {}

    static byte[] encodeUnchecked(Object record) {
      try {
        return encode(record);
      } catch (Exception e) {
        throw new UncheckedIOException(new IOException(e));
      }
    }


    static byte[] encode(Object record) throws Exception {
      try {
        return (byte[]) record.getClass().getMethod("toByteArray").invoke(record);
      } catch (NoSuchMethodException noCodec) {
        Class<?> interop = interopOf(record.getClass());
        Object reference = interop.getMethod("to", record.getClass()).invoke(null, record);
        return (byte[]) reference.getClass().getMethod("toByteArray").invoke(reference);
      }
    }

    @SuppressWarnings("unchecked")
    static <T> T decode(Class<T> recordType, byte[] bytes) throws Exception {
      try {
        return (T) recordType.getMethod("fromBytes", byte[].class).invoke(null, (Object) bytes);
      } catch (NoSuchMethodException noCodec) {
        Class<?> interop = interopOf(recordType);
        Class<?> reference = interop.getMethod("to", recordType).getReturnType();
        Object parsed = reference.getMethod("parseFrom", byte[].class).invoke(null, (Object) bytes);
        return (T) interop.getMethod("from", reference).invoke(null, parsed);
      }
    }

    private static Class<?> interopOf(Class<?> recordType) {
      return Arrays.stream(recordType.getDeclaredClasses())
          .filter(nested -> nested.getSimpleName().equals("Interop"))
          .findFirst()
          .orElseThrow(() -> new IllegalStateException(recordType.getName() + " has no Interop"));
    }
  }

  /** The nested id view of {@code line-full}. */
  public static LineId lineId() {
    return LineId.builder().itemId(itemId()).line(2).build();
  }

  /** The cross-file view of {@code line-full}. */
  public static Audit audit() {
    return Audit.builder().author("ada").remark("checked").build();
  }

  /** {@link #lineFull()} with the cross-file view present but empty. */
  public static Line lineAuditEmpty() {
    return lineFull().toBuilder().audit(Audit.builder().build()).build();
  }

  /** {@link #lineFull()} with the id view inside its nested view present but empty. */
  public static Line lineItemIdEmpty() {
    return lineFull().toBuilder()
        .lineId(LineId.builder().itemId(ItemId.builder().build()).line(3).build())
        .build();
  }

  /** A line over the nested view, with a direct field and the cross-file view. */
  public static Line lineFull() {
    return Line.builder().lineId(lineId()).quantity(5).audit(audit()).build();
  }

  private interface FieldWriter {
    void write(CodedOutputStream out) throws IOException;
  }

  private static byte[] append(byte[] prefix, FieldWriter fields) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    bytes.write(prefix);
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    fields.write(out);
    out.flush();
    return bytes.toByteArray();
  }
}
