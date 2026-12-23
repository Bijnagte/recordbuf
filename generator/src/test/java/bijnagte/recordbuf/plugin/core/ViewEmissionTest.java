package bijnagte.recordbuf.plugin.core;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.annotateField;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.generateShop;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.oneLine;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.shop;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * U3 of the message view composition plan: every view gets a view interface (KTD4), and the view's
 * own record implements it and returns itself from {@code to<View>()} (R1, R36).
 */
class ViewEmissionTest {

  private static Map<String, String> sources;

  @BeforeAll
  static void generate() {
    sources = generateShop(shop());
  }

  private static String source(String path) {
    return source(sources, path);
  }

  private static String source(Map<String, String> sources, String path) {
    String source = sources.get(path);
    assertNotNull(source, "no " + path + " in " + sources.keySet());
    return source;
  }

  // --- the interface ---

  @Test
  void aTopLevelViewGetsItsOwnInterfaceFileWithAJavadoc() {
    String iface = source("shop/PetIdView.java");

    assertTrue(iface.contains("\npackage shop;"), iface);
    String flat = oneLine(iface);
    assertTrue(flat.contains("The view interface of the {@code PetId} proto"), flat);
    assertTrue(
        flat.contains(" */ @Generated(\"protoc-gen-recordbuf\") public interface PetIdView {"),
        flat);
    assertTrue(flat.contains(" String id();"), flat);
    assertTrue(flat.contains(" PetId toPetId();"), flat);
  }

  @Test
  void theInterfaceDeclaresNoCarrierAndNoFlattenedComponent() {
    String flat = oneLine(source("shop/OrderLineIdView.java"));

    assertFalse(flat.contains("unknownFields"), flat);
    assertFalse(flat.contains("jsonExtras"), flat);
    assertFalse(flat.contains("orderId()"), flat);
  }

  @Test
  void aViewOneofIsDeclaredWithItsSealedInterfaceType() {
    String flat = oneLine(source("shop/PetDataView.java"));

    assertTrue(flat.contains(" String name();"), flat);
    assertTrue(flat.contains(" int legs();"), flat);
    assertTrue(flat.contains("import shop.PetData.Kind;"), flat);
    assertTrue(flat.contains(" @Nullable Kind kind();"), flat);
    assertTrue(flat.contains(" PetData toPetData();"), flat);
  }

  @Test
  void aRequiredInnerViewIsExtended() {
    String flat = oneLine(source("shop/OrderLineIdView.java"));

    assertTrue(flat.contains("public interface OrderLineIdView extends OrderIdView {"), flat);
    assertTrue(flat.contains(" int line();"), flat);
    assertTrue(flat.contains(" OrderLineId toOrderLineId();"), flat);
    assertFalse(flat.contains("String order()"), "inherited from OrderIdView: " + flat);
  }

  @Test
  void aNullableInnerViewsLeavesAreDeclaredNullableAndBoxed() {
    String flat = oneLine(source("shop/PetSummaryView.java"));

    assertTrue(flat.contains("public interface PetSummaryView {"), flat);
    assertTrue(flat.contains(" @Nullable Long addedAt();"), flat);
    assertTrue(flat.contains(" @Nullable Long version();"), flat);
    assertTrue(flat.contains(" String title();"), flat);
    assertFalse(flat.contains("toPetMetadata"), flat);
  }

  @Test
  void aNestedViewGetsANestedInterfaceBesideItsRecord() {
    String flat = oneLine(source("shop/Outer.java"));

    assertTrue(flat.contains("public interface InnerView {"), flat);
    assertTrue(flat.contains(" String label();"), flat);
    assertTrue(flat.contains(" Inner toInner();"), flat);
    assertFalse(sources.containsKey("shop/InnerView.java"), sources.keySet().toString());
  }

  // --- field_java_annotation on a leaf ---

  @Test
  void aLeafsFieldAnnotationsAreOnItsInterfaceMethodInOrderAndImported() {
    Map<String, String> annotated =
        generateShop(
            annotateField(shop(), "PetId", "id", "com.example.Marker", "com.example.Second"));
    String iface = source(annotated, "shop/PetIdView.java");

    assertTrue(iface.contains("import com.example.Marker;"), iface);
    assertTrue(iface.contains("import com.example.Second;"), iface);
    assertTrue(oneLine(iface).contains(" @Marker @Second String id();"), iface);
  }

  @Test
  void aNullableViewLeafsFieldAnnotationFollowsNullableOnTheInterfaceMethod() {
    Map<String, String> annotated =
        generateShop(annotateField(shop(), "PetMetadata", "version", "com.example.Marker"));

    String metadata = source(annotated, "shop/PetMetadataView.java");
    assertTrue(oneLine(metadata).contains(" @Marker long version();"), metadata);
    String summary = source(annotated, "shop/PetSummaryView.java");
    assertTrue(summary.contains("import com.example.Marker;"), summary);
    assertTrue(oneLine(summary).contains(" @Nullable @Marker Long version();"), summary);
    assertFalse(oneLine(summary).contains("@Marker Long addedAt();"), summary);
  }

  // --- the view's own record ---

  @Test
  void aViewRecordImplementsItsInterfaceAndReturnsItself() {
    String flat = oneLine(source("shop/PetId.java"));

    assertTrue(flat.contains(") implements PetIdView, ProtobufMessage, RecognizesEnums<"), flat);
    assertTrue(flat.contains("@Override public PetId toPetId() { return this; }"), flat);
  }

  @Test
  void aNestedViewRecordImplementsItsNestedInterface() {
    String flat = oneLine(source("shop/Outer.java"));

    assertTrue(
        flat.contains(") implements Outer.InnerView, ProtobufMessage, RecognizesEnums<"), flat);
    assertTrue(flat.contains("@Override public Inner toInner() { return this; }"), flat);
  }

  @Test
  void aViewThatFlattensAViewImplementsOnlyItsOwnInterface() {
    String flat = oneLine(source("shop/OrderLineId.java"));

    assertTrue(
        flat.contains(") implements OrderLineIdView, ProtobufMessage, RecognizesEnums<"), flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"order\") public String order() { return orderId.order(); }"),
        flat);
    assertTrue(flat.contains("@Override public OrderId toOrderId() { return orderId; }"), flat);
    assertTrue(
        flat.contains("@Override public OrderLineId toOrderLineId() { return this; }"), flat);
  }

  @Test
  void aViewWithANullableInnerViewOverridesItsNullableLeaves() {
    String flat = oneLine(source("shop/PetSummary.java"));

    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"version\") @Nullable public Long version() {"
                + " return metadata == null ? null : metadata.version(); }"),
        flat);
  }
}
