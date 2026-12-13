package bijnagte.recordbuf.fixture.view;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.GoldenMatrix;
import bijnagte.recordbuf.fixture.golden.GoldenStore;
import bijnagte.recordbuf.fixture.golden.format.JacksonFormat;
import bijnagte.recordbuf.fixture.golden.format.Proto3JsonFormat;
import bijnagte.recordbuf.fixture.view.rec.Gadget;
import bijnagte.recordbuf.fixture.view.rec.Item;
import bijnagte.recordbuf.fixture.view.rec.ItemData;
import bijnagte.recordbuf.fixture.view.rec.ItemId;
import bijnagte.recordbuf.fixture.view.rec.ItemMetadata;
import bijnagte.recordbuf.fixture.view.rec.Line;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The {@code view} golden family (see {@link ViewCases}), checked forward and reverse in all five
 * formats, plus the behaviour the goldens do not show by themselves: AE1 (an absent and a
 * present-but-empty nullable view encode as protobuf-java does, and an absent not_null view is a
 * violation), AE3 (one value is flat in Jackson JSON and nested in proto3 JSON), R14 (a view keeps
 * its own unknown fields) and AE8 (a flattened oneof answers with its sealed case).
 *
 * <p>The protobuf-java reference types live in this test's own package and share the records'
 * simple names; the records are imported, so the references are named fully qualified.
 */
class ViewTest {

  private static final ViewCases SOURCE = new ViewCases();
  private static final JsonMapper JSON = new JsonMapper();

  @TestFactory
  Stream<DynamicNode> viewCases_matchTheirGoldensForwardAndReverse() {
    return GoldenMatrix.of(GoldenStore.classpath(), SOURCE.formats()).tests(SOURCE.cases());
  }

  private static bijnagte.recordbuf.fixture.view.Item.Builder referenceItem() {
    return bijnagte.recordbuf.fixture.view.Item.newBuilder()
        .setItemId(
            bijnagte.recordbuf.fixture.view.ItemId.newBuilder()
                .setId(ViewCases.ITEM_UUID.toString()))
        .setData(bijnagte.recordbuf.fixture.view.ItemData.newBuilder().setName("nut"));
  }

  // --- AE1 ---

  @Test
  void anAbsentNullableViewIsNullFlatAndReEncodesWithoutTheField() throws IOException {
    byte[] reference = referenceItem().build().toByteArray();

    Item item = Item.fromBytes(reference);

    assertEquals(ItemId.builder().id(ViewCases.ITEM_UUID).build(), item.itemId());
    assertNull(item.metadata());
    assertNull(item.addedAt());
    assertNull(item.revision());
    assertArrayEquals(reference, item.toByteArray());
  }

  @Test
  void aPresentEmptyNullableViewReEncodesAsTheEmptySubMessageProtobufJavaWrites()
      throws IOException {
    byte[] reference =
        referenceItem()
            .setMetadata(bijnagte.recordbuf.fixture.view.ItemMetadata.getDefaultInstance())
            .build()
            .toByteArray();

    Item item = Item.fromBytes(reference);

    assertEquals(ItemMetadata.builder().build(), item.metadata());
    assertArrayEquals(reference, item.toByteArray());
    assertArrayEquals(reference, ViewCases.itemMetadataEmpty().toByteArray());
  }

  @Test
  void anAbsentNotNullViewIsADecodeViolation() {
    byte[] onlyData =
        bijnagte.recordbuf.fixture.view.Item.newBuilder()
            .setData(bijnagte.recordbuf.fixture.view.ItemData.newBuilder().setName("nut"))
            .build()
            .toByteArray();

    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> Item.fromBytes(onlyData));

    assertEquals(List.of("itemId"), paths(e));
  }

  @Test
  void anOmittedNotNullViewIsAConstructionViolation() {
    ConstraintViolationException e =
        assertThrows(
            ConstraintViolationException.class,
            () -> Line.builder().quantity(1).audit(ViewCases.audit()).build());

    assertEquals(List.of("lineId"), paths(e));
  }

  @Test
  void anAbsentNotNullViewIsAnInteropViolation() {
    bijnagte.recordbuf.fixture.view.Item reference =
        bijnagte.recordbuf.fixture.view.Item.newBuilder()
            .setData(bijnagte.recordbuf.fixture.view.ItemData.newBuilder().setName("nut"))
            .build();

    ConstraintViolationException e =
        assertThrows(ConstraintViolationException.class, () -> Item.Interop.from(reference));

    assertEquals(List.of("itemId"), paths(e));
  }

  private static List<String> paths(ConstraintViolationException e) {
    List<String> out = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      out.add(v.getPropertyPath().toString());
    }
    return out;
  }

  // --- AE3 ---

  @Test
  void oneValueIsFlatInJacksonAndNestedInProto3Json() throws Exception {
    Item item = ViewCases.itemFull();

    JsonNode jackson = JSON.readTree(new JacksonFormat().serialize(item));
    JsonNode proto3 = JSON.readTree(new Proto3JsonFormat().serialize(item));

    for (String leaf : List.of("id", "name", "addedAt")) {
      assertTrue(jackson.has(leaf), leaf + " is a top-level Jackson property: " + jackson);
      assertFalse(proto3.has(leaf), leaf + " is not a top-level proto3 property: " + proto3);
    }
    for (String view : List.of("itemId", "data", "metadata")) {
      assertFalse(jackson.has(view), view + " is not a Jackson property: " + jackson);
      assertTrue(proto3.has(view), view + " is a proto3 JSON object: " + proto3);
    }
    assertEquals(ViewCases.ITEM_UUID.toString(), proto3.at("/itemId/id").stringValue());
    assertEquals("2024-05-06T07:08:09.123Z", proto3.at("/metadata/addedAt").stringValue());
  }

  // --- R14 ---

  @Test
  void eachRecordKeepsItsOwnUnknownFields() throws IOException {
    Item item = ViewCases.itemWithUnknownFields();

    assertFalse(item.unknownFields().isEmpty(), "the item's own unknown field");
    assertFalse(item.data().unknownFields().isEmpty(), "the data view's unknown field");
    assertTrue(item.itemId().unknownFields().isEmpty());
    assertEquals(item, Item.fromBytes(item.toByteArray()));
  }

  // --- AE8 ---

  @Test
  void aFlattenedOneofAnswersWithItsSealedCase() {
    Item item = ViewCases.itemFull();

    ItemData.Kind kind = item.kind();

    assertSame(item.data().kind(), kind);
    assertEquals(Gadget.builder().model("G-1").build(), kind);
  }
}
