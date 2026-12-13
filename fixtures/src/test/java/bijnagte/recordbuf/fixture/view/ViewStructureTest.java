package bijnagte.recordbuf.fixture.view;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.view.rec.Audit;
import bijnagte.recordbuf.fixture.view.rec.AuditView;
import bijnagte.recordbuf.fixture.view.rec.Item;
import bijnagte.recordbuf.fixture.view.rec.ItemData;
import bijnagte.recordbuf.fixture.view.rec.ItemDataView;
import bijnagte.recordbuf.fixture.view.rec.ItemId;
import bijnagte.recordbuf.fixture.view.rec.ItemIdView;
import bijnagte.recordbuf.fixture.view.rec.ItemMetadata;
import bijnagte.recordbuf.fixture.view.rec.ItemMetadataView;
import bijnagte.recordbuf.fixture.view.rec.Line;
import bijnagte.recordbuf.fixture.view.rec.LineId;
import bijnagte.recordbuf.fixture.view.rec.LineIdView;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * The generated Java surface of {@code view.proto} and {@code view_far.proto}, checked by
 * reflection: which interfaces each record implements, the {@code to<View>()} and {@code toKey()}
 * methods, and the flat accessors next to the view components. These are structural checks, not
 * goldens.
 */
class ViewStructureTest {

  private static Set<Class<?>> interfaces(Class<?> type) {
    return Set.of(type.getInterfaces());
  }

  private static List<String> components(Class<?> record) {
    return Arrays.stream(record.getRecordComponents()).map(RecordComponent::getName).toList();
  }

  // --- implements (R10, R1) ---

  @Test
  void eachViewRecordImplementsItsOwnViewInterface() {
    assertTrue(interfaces(ItemId.class).contains(ItemIdView.class));
    assertTrue(interfaces(ItemData.class).contains(ItemDataView.class));
    assertTrue(interfaces(ItemMetadata.class).contains(ItemMetadataView.class));
    assertTrue(interfaces(LineId.class).contains(LineIdView.class));
    assertTrue(interfaces(Audit.class).contains(AuditView.class), "the cross-file view");
  }

  @Test
  void aCompositeImplementsTheInterfacesOfItsRequiredViewsOnly() {
    assertTrue(interfaces(Item.class).containsAll(Set.of(ItemIdView.class, ItemDataView.class)));
    assertFalse(ItemMetadataView.class.isAssignableFrom(Item.class), "metadata is nullable");
    assertTrue(interfaces(Line.class).contains(LineIdView.class));
    assertFalse(AuditView.class.isAssignableFrom(Line.class), "audit is nullable");
  }

  @Test
  void aNestedViewInterfaceExtendsTheInterfaceOfTheViewItRequires() {
    assertEquals(Set.of(ItemIdView.class), interfaces(LineIdView.class));
    assertTrue(ItemIdView.class.isAssignableFrom(Line.class));
  }

  // --- to<View>() and toKey() (R36) ---

  @Test
  void eachViewInterfaceDeclaresItsToViewMethod() throws NoSuchMethodException {
    assertEquals(ItemId.class, ItemIdView.class.getMethod("toItemId").getReturnType());
    assertEquals(ItemData.class, ItemDataView.class.getMethod("toItemData").getReturnType());
    assertEquals(
        ItemMetadata.class, ItemMetadataView.class.getMethod("toItemMetadata").getReturnType());
    assertEquals(LineId.class, LineIdView.class.getMethod("toLineId").getReturnType());
    assertEquals(Audit.class, AuditView.class.getMethod("toAudit").getReturnType());
  }

  @Test
  void aViewReturnsItselfAndACompositeReturnsItsComponent() {
    Item item = ViewCases.itemFull();
    Line line = ViewCases.lineFull();

    assertSame(item.itemId(), item.toItemId());
    assertSame(item.data(), item.toItemData());
    assertSame(item.itemId(), item.itemId().toItemId());
    assertSame(line.lineId(), line.toLineId());
    assertSame(line.lineId().itemId(), line.toItemId());
    assertSame(line.audit(), line.audit().toAudit());
  }

  @Test
  void everyViewRecordHasToKey() throws NoSuchMethodException {
    for (Class<?> view :
        List.of(ItemId.class, ItemData.class, ItemMetadata.class, LineId.class, Audit.class)) {
      Method toKey = view.getMethod("toKey");
      assertEquals(view, toKey.getReturnType(), view.getSimpleName());
    }
  }

  @Test
  void toKeyDropsUnknownFieldsDownTheViewTree() throws Exception {
    LineId decoded = LineId.fromBytes(withUnknownVarint(ViewCases.lineId().toByteArray()));
    LineId clean = ViewCases.lineId();

    assertFalse(decoded.unknownFields().isEmpty());
    assertEquals(clean, decoded.toKey());
    assertSame(clean, clean.toKey());
  }

  private static byte[] withUnknownVarint(byte[] prefix) throws IOException {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    bytes.write(prefix);
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    out.writeUInt64(ViewCases.UNKNOWN_IN_VIEW_FIELD, 5L);
    out.flush();
    return bytes.toByteArray();
  }

  // --- flat accessors (R11) ---

  @Test
  void aCompositeKeepsItsViewsAsComponentsAndExposesTheirLeavesFlat() {
    assertEquals(
        List.of("itemId", "data", "metadata", "note", "jsonExtras", "unknownFields"),
        components(Item.class));
    Set<String> methods =
        Arrays.stream(Item.class.getMethods()).map(Method::getName).collect(Collectors.toSet());
    assertTrue(
        methods.containsAll(Set.of("id", "name", "quantity", "kind", "addedAt", "revision")),
        methods.toString());
    assertEquals(
        List.of("lineId", "quantity", "audit", "jsonExtras", "unknownFields"),
        components(Line.class));
  }

  @Test
  void flatAccessorsReadThroughTheViewsAndANullableViewLeafIsNullWhenAbsent() {
    Item item = ViewCases.itemFull();
    Item absent = ViewCases.itemMetadataAbsent();
    Line line = ViewCases.lineFull();

    UUID id = item.id();
    assertEquals(ViewCases.ITEM_UUID, id);
    assertEquals("widget", item.name());
    assertEquals(3, item.quantity());
    assertEquals(Instant.parse("2024-05-06T07:08:09.123Z"), item.addedAt());
    assertEquals(7L, item.revision());
    assertEquals(null, absent.addedAt());
    assertEquals(null, absent.revision());
    assertEquals(ViewCases.ITEM_UUID, line.id(), "a leaf of the view the nested view flattens");
    assertEquals(2, line.line());
    assertEquals("ada", line.author());
    @Nullable String noAuthor = line.toBuilder().audit(null).build().author();
    assertEquals(null, noAuthor);
  }

  @Test
  void aFlatLeafOfANullableViewIsAnnotatedNullable() throws NoSuchMethodException {
    assertTrue(
        Item.class
            .getMethod("addedAt")
            .getAnnotatedReturnType()
            .isAnnotationPresent(Nullable.class));
  }
}
