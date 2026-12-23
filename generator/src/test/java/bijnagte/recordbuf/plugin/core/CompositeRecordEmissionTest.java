package bijnagte.recordbuf.plugin.core;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.PLAIN;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.SHOP;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.annotateField;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.compileAndRun;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.generate;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.generateShop;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.oneLine;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.pet;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.plain;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.shop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MessageOptions;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import recordbuf.RecordbufOptions;

/**
 * U3 of the message view composition plan: a composite record keeps each flattened view as a
 * component, exposes every leaf of its view tree through a delegating flat accessor (KTD3, R11,
 * R31, R35), implements the interface of each required view and returns the component from its
 * {@code to<View>()} (R10, R36). A nullable view's leaves are {@code @Nullable} and null-guarded,
 * and add no interface (AE9).
 */
class CompositeRecordEmissionTest {

  /** The generated record {@code shop.<name>} of {@code sources}, on one line. */
  private static String record(Map<String, String> sources, String name) {
    String source = sources.get("shop/" + name + ".java");
    assertNotNull(source, "no " + name + " in " + sources.keySet());
    return oneLine(source);
  }

  private static String petSource(Map<String, String> sources) {
    return record(sources, "Pet");
  }

  // --- AE9: required and nullable views ---

  @Test
  void aCompositeImplementsTheInterfacesOfItsRequiredViewsOnly() {
    String flat = petSource(generateShop(shop()));

    assertTrue(
        flat.contains(") implements PetIdView, PetDataView, ProtobufMessage, RecognizesEnums<"),
        flat);
    assertFalse(flat.contains("PetMetadataView"), flat);
  }

  @Test
  void aRequiredViewsLeavesDelegateToTheComponent() {
    String flat = petSource(generateShop(shop()));

    assertTrue(
        flat.contains("@Override @JsonProperty(\"id\") public String id() { return petId.id(); }"),
        flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"name\") public String name() { return data.name(); }"),
        flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"legs\") public int legs() { return data.legs(); }"),
        flat);
  }

  @Test
  void toViewReturnsTheComponentAndANullableViewHasNone() {
    String flat = petSource(generateShop(shop()));

    assertTrue(flat.contains("@Override public PetId toPetId() { return petId; }"), flat);
    assertTrue(flat.contains("@Override public PetData toPetData() { return data; }"), flat);
    assertFalse(flat.contains("toPetMetadata"), flat);
  }

  @Test
  void aNullableViewsLeavesAreNullableNullGuardedAndBoxed() {
    String flat = petSource(generateShop(shop()));

    assertTrue(
        flat.contains(
            "@Nullable public Long addedAt() { return metadata == null ? null :"
                + " metadata.addedAt(); }"),
        flat);
    assertTrue(
        flat.contains(
            "@Nullable public Long version() { return metadata == null ? null :"
                + " metadata.version(); }"),
        flat);
    assertFalse(flat.contains("@Override @Nullable public Long addedAt()"), flat);
  }

  // --- AE8: view oneofs ---

  @Test
  void aViewOneofIsExposedByDelegation() {
    String flat = petSource(generateShop(shop()));

    assertTrue(
        flat.contains("@Override @Nullable public Kind kind() { return data.kind(); }"), flat);
    assertFalse(flat.contains("interface Kind"), "the oneof types stay in PetData: " + flat);
  }

  // --- AE7: views of views ---

  @Test
  void aViewOfAViewDelegatesThroughTheInnerViewsOwnAccessors() {
    String flat = record(generateShop(shop()), "OrderLine");

    assertTrue(
        flat.contains(") implements OrderLineIdView, ProtobufMessage, RecognizesEnums<"), flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"order\") public String order() { return orderLineId.order(); }"),
        flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"line\") public int line() { return orderLineId.line(); }"),
        flat);
    assertTrue(
        flat.contains("@Override public OrderLineId toOrderLineId() { return orderLineId; }"),
        flat);
    assertTrue(
        flat.contains("@Override public OrderId toOrderId() { return orderLineId.toOrderId(); }"),
        flat);
  }

  @Test
  void aNullableViewInsideARequiredViewKeepsItsLeavesNullable() {
    String flat = record(generateShop(shop()), "Listing");

    assertTrue(
        flat.contains(") implements PetSummaryView, ProtobufMessage, RecognizesEnums<"), flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"version\") @Nullable public Long version() { return summary.version(); }"),
        flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"title\") public String title() { return summary.title(); }"),
        flat);
  }

  @Test
  void aNullableNestedViewOfAnotherRecordIsAnnotatedOnItsSimpleName() {
    String flat = record(generateShop(shop()), "Holder");

    assertTrue(flat.contains("import shop.Outer.Inner;"), flat);
    assertTrue(flat.contains("@Nullable Inner badge"), flat);
    assertFalse(flat.contains("Outer.@Nullable Inner"), flat);
    assertTrue(
        flat.contains(
            "@Nullable public String label() { return badge == null ? null : badge.label(); }"),
        flat);
  }

  @Test
  void aNestedCompositeRequiresASiblingNestedView() {
    String flat = record(generateShop(shop()), "Outer");

    assertTrue(flat.contains("record Sibling("), flat);
    assertTrue(
        flat.contains(") implements Outer.InnerView, ProtobufMessage, RecognizesEnums<"), flat);
    assertTrue(
        flat.contains(
            "@Override @JsonProperty(\"label\") public String label() { return inner.label(); }"),
        flat);
    assertTrue(flat.contains("@Override public Inner toInner() { return inner; }"), flat);
  }

  @Test
  void aRecordFlattensAViewNestedInItselfAsANullableField() {
    String flat = record(generateShop(shop()), "Outer");

    assertTrue(
        flat.contains(
            "@Nullable public String label() { return inner == null ? null : inner.label(); }"),
        flat);
  }

  // --- field_java_annotation on a leaf ---

  @Test
  void aLeafsFieldAnnotationFollowsTheGeneratedOnesOnTheFlatAccessor() {
    Map<String, String> sources =
        generateShop(
            annotateField(shop(), "PetId", "id", "com.example.Marker", "com.example.Second"));

    String pet = Objects.requireNonNull(sources.get("shop/Pet.java"));
    assertTrue(pet.contains("import com.example.Marker;"), pet);
    assertTrue(pet.contains("import com.example.Second;"), pet);
    assertTrue(
        oneLine(pet)
            .contains(
                "@Override @JsonProperty(\"id\") @Marker @Second public String id() {"
                    + " return petId.id(); }"),
        pet);
    // the view's own record keeps it on its component only
    String petId = record(sources, "PetId");
    assertTrue(petId.contains("@Marker @Second String id"), petId);
    assertEquals(1, petId.split("@Marker", -1).length - 1, petId);
  }

  @Test
  void aNullableViewLeafsFieldAnnotationFollowsNullableOnTheFlatAccessor() {
    String flat =
        petSource(
            generateShop(annotateField(shop(), "PetMetadata", "version", "com.example.Marker")));

    assertTrue(
        flat.contains(
            "@JsonProperty(\"version\") @Nullable @Marker public Long version() {"
                + " return metadata == null ? null : metadata.version(); }"),
        flat);
    assertFalse(flat.contains("@Marker public Long addedAt()"), flat);
  }

  @Test
  void aLeafsFieldAnnotationReachesTheFlatAccessorsThroughNestedViews() {
    Map<String, String> sources =
        generateShop(
            annotateField(
                annotateField(shop(), "OrderId", "order", "com.example.Marker"),
                "PetMetadata",
                "version",
                "com.example.Marker"));

    assertTrue(
        record(sources, "OrderLine")
            .contains(
                "@Override @JsonProperty(\"order\") @Marker public String order() {"
                    + " return orderLineId.order(); }"),
        record(sources, "OrderLine"));
    assertTrue(
        record(sources, "OrderLineId")
            .contains(
                "@Override @JsonProperty(\"order\") @Marker public String order() {"
                    + " return orderId.order(); }"),
        record(sources, "OrderLineId"));
    assertTrue(
        record(sources, "Listing")
            .contains(
                "@Override @JsonProperty(\"version\") @Nullable @Marker public Long version() {"
                    + " return summary.version(); }"),
        record(sources, "Listing"));
  }

  @Test
  void aFieldAnnotationOfANonViewMessageStaysOnItsComponentOnly() {
    Map<String, String> sources =
        generate(
            "avro=off",
            List.of(annotateField(plain(), "Thing", "name", "com.example.Marker")),
            PLAIN);
    String thing = oneLine(Objects.requireNonNull(sources.get("plain/Thing.java")));

    assertTrue(thing.contains("@Marker String name"), thing);
    assertEquals(1, thing.split("@Marker", -1).length - 1, thing);
  }

  // --- the implements clause and unchanged output ---

  @Test
  void aJavaInterfaceComesBeforeTheViewInterfaces() {
    MessageOptions.Builder options = MessageOptions.newBuilder();
    options.addExtension(RecordbufOptions.javaInterface, "com.example.Marker");

    String flat = petSource(generateShop(shop(pet().setOptions(options))));

    assertTrue(
        flat.contains(
            ") implements Marker, PetIdView, PetDataView, ProtobufMessage, RecognizesEnums<"),
        flat);
  }

  @Test
  void aFileWithoutViewsGeneratesTheSameOutputBesideAFileWithViews() {
    Map<String, String> alone = generate("", List.of(plain()), PLAIN);
    Map<String, String> beside = generate("", List.of(plain(), shop()), PLAIN, SHOP);

    Map<String, String> plainBeside =
        beside.entrySet().stream()
            .filter(e -> alone.containsKey(e.getKey()))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    assertEquals(alone, plainBeside);
    assertFalse(alone.values().stream().anyMatch(s -> s.contains("View")), alone.toString());
  }

  // --- compiled and run ---

  /** Builds composites and reads them through their flat accessors and view interfaces. */
  private static final String DRIVER =
"""
      package e2e;

      import java.util.LinkedHashMap;
      import java.util.Map;
import java.util.Objects;
      import shop.Holder;
      import shop.Listing;
      import shop.OrderId;
      import shop.OrderIdView;
      import shop.OrderLine;
      import shop.OrderLineId;
      import shop.Outer;
      import shop.Pet;
      import shop.PetData;
      import shop.PetDataView;
      import shop.PetId;
      import shop.PetIdView;
      import shop.PetMetadata;
      import shop.PetSummary;

      public final class Driver {
        private Driver() {}

        static String idOf(PetIdView id) {
          return id.id();
        }

        static String nameOf(PetDataView data) {
          return data.name();
        }

        static String orderOf(OrderIdView id) {
          return id.order();
        }

        public static Map<String, Object> run() {
          PetId petId = PetId.builder().id("p1").build();
          PetData data =
              PetData.builder().name("Rex").legs(4).kind(new PetData.Kind.SkuValue("SKU-1")).build();
          Pet pet = Pet.builder().petId(petId).data(data).build();
          Pet withMetadata =
              pet.toBuilder().metadata(PetMetadata.builder().addedAt(7L).version(2L).build()).build();
          OrderLineId lineId =
              OrderLineId.builder().orderId(OrderId.builder().order("o1").build()).line(3).build();
          OrderLine line = OrderLine.builder().orderLineId(lineId).quantity(5).build();
          Outer.Sibling sibling =
              Outer.Sibling.builder()
                  .inner(Outer.Inner.builder().label("in").build())
                  .other("x")
                  .build();
          Outer.InnerView innerView = sibling;
          Holder holder = Holder.builder().badge(Outer.Inner.builder().label("t").build()).build();
          Listing listing =
              Listing.builder().summary(PetSummary.builder().title("s").build()).build();

          Map<String, Object> out = new LinkedHashMap<>();
          out.put("id", idOf(pet));
          out.put("name", nameOf(pet));
          out.put("legs", pet.legs());
          out.put("kind", pet.kind());
          out.put("kindIsTheComponents", pet.kind() == data.kind());
          out.put("toPetIdIsTheComponent", pet.toPetId() == petId);
          out.put("petIdToPetIdIsItself", petId.toPetId() == petId);
          out.put("addedAtWithoutMetadata", String.valueOf(pet.addedAt()));
          out.put("addedAt", withMetadata.addedAt());
          out.put("version", withMetadata.version());
          out.put("order", orderOf(line));
          out.put("line", line.line());
          out.put("toOrderIdIsTheInnerComponent", line.toOrderId() == lineId.orderId());
          out.put("label", sibling.label());
          out.put("toInnerIsTheComponent", innerView.toInner() == sibling.inner());
          out.put("outerLabelWithoutInner", String.valueOf(Outer.builder().build().label()));
          out.put("labelWithoutTag", String.valueOf(Holder.builder().build().label()));
          out.put("holderLabel", holder.label());
          out.put("listingVersion", String.valueOf(listing.version()));
          out.put("listingTitle", listing.title());
          return out;
        }
      }
""";

  /** A runtime annotation that may sit on a record component's field and accessor only. */
  private static final String MARKER =
      """
      package e2e;

      import java.lang.annotation.ElementType;
      import java.lang.annotation.Retention;
      import java.lang.annotation.RetentionPolicy;
      import java.lang.annotation.Target;

      @Retention(RetentionPolicy.RUNTIME)
      @Target({ElementType.METHOD, ElementType.FIELD})
      public @interface Marker {}
      """;

  /** Reads through reflection which view and composite accessors carry {@code e2e.Marker}. */
  private static final String MARKER_DRIVER =
      """
      package e2e;

      import java.util.LinkedHashMap;
      import java.util.Map;

      public final class Driver {
        private Driver() {}

        static boolean marked(String type, String method) throws ReflectiveOperationException {
          return Class.forName(type).getMethod(method).isAnnotationPresent(Marker.class);
        }

        public static Map<String, Object> run() throws ReflectiveOperationException {
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("PetIdView.id", marked("shop.PetIdView", "id"));
          out.put("PetId.id", marked("shop.PetId", "id"));
          out.put("Pet.id", marked("shop.Pet", "id"));
          out.put("Pet.version", marked("shop.Pet", "version"));
          out.put("Listing.version", marked("shop.Listing", "version"));
          out.put("Pet.addedAt", marked("shop.Pet", "addedAt"));
          return out;
        }
      }
      """;

  @Test
  void aRuntimeLeafAnnotationIsOnTheCompiledViewAndCompositeMethods() throws Exception {
    FileDescriptorProto annotated =
        annotateField(
            annotateField(shop(), "PetId", "id", "e2e.Marker"),
            "PetMetadata",
            "version",
            "e2e.Marker");
    Map<String, String> sources =
        new LinkedHashMap<>(generate("avro=off", List.of(annotated), SHOP));
    sources.put("e2e/Marker.java", MARKER);

    Map<?, ?> out = compileAndRun(sources, MARKER_DRIVER);

    assertEquals(true, out.get("PetIdView.id"));
    assertEquals(true, out.get("PetId.id"));
    assertEquals(true, out.get("Pet.id"));
    assertEquals(true, out.get("Pet.version"));
    assertEquals(true, out.get("Listing.version"));
    assertEquals(false, out.get("Pet.addedAt"));
  }

  @Test
  void theCompositesCompileWithoutWarningsAndReadThroughTheirViews() throws Exception {
    Map<?, ?> out = compileAndRun(generate("avro=off", List.of(shop()), SHOP), DRIVER);

    assertEquals("p1", out.get("id"));
    assertEquals("Rex", out.get("name"));
    assertEquals(4, out.get("legs"));
    assertEquals(
        "shop.PetData$Kind$SkuValue", Objects.requireNonNull(out.get("kind")).getClass().getName());
    assertEquals(true, out.get("kindIsTheComponents"));
    assertEquals(true, out.get("toPetIdIsTheComponent"));
    assertEquals(true, out.get("petIdToPetIdIsItself"));
    assertEquals("null", out.get("addedAtWithoutMetadata"));
    assertEquals(7L, out.get("addedAt"));
    assertEquals(2L, out.get("version"));
    assertEquals("o1", out.get("order"));
    assertEquals(3, out.get("line"));
    assertEquals(true, out.get("toOrderIdIsTheInnerComponent"));
    assertEquals("in", out.get("label"));
    assertEquals(true, out.get("toInnerIsTheComponent"));
    assertEquals("null", out.get("outerLabelWithoutInner"));
    assertEquals("null", out.get("labelWithoutTag"));
    assertEquals("t", out.get("holderLabel"));
    assertEquals("null", out.get("listingVersion"));
    assertEquals("s", out.get("listingTitle"));
  }
}
