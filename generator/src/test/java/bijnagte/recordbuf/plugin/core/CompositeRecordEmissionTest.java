package bijnagte.recordbuf.plugin.core;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.PLAIN;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.SHOP;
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

import com.google.protobuf.DescriptorProtos.MessageOptions;
import java.io.File;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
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

    assertTrue(flat.contains(") implements PetIdView, PetDataView, ProtobufMessage {"), flat);
    assertFalse(flat.contains("PetMetadataView"), flat);
  }

  @Test
  void aRequiredViewsLeavesDelegateToTheComponent() {
    String flat = petSource(generateShop(shop()));

    assertTrue(flat.contains("@Override public String id() { return petId.id(); }"), flat);
    assertTrue(flat.contains("@Override public String name() { return data.name(); }"), flat);
    assertTrue(flat.contains("@Override public int legs() { return data.legs(); }"), flat);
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
        flat.contains("@Override public PetData.@Nullable Kind kind() { return data.kind(); }"),
        flat);
    assertFalse(flat.contains("interface Kind"), "the oneof types stay in PetData: " + flat);
  }

  // --- AE7: views of views ---

  @Test
  void aViewOfAViewDelegatesThroughTheInnerViewsOwnAccessors() {
    String flat = record(generateShop(shop()), "OrderLine");

    assertTrue(flat.contains(") implements OrderLineIdView, ProtobufMessage {"), flat);
    assertTrue(
        flat.contains("@Override public String order() { return orderLineId.order(); }"), flat);
    assertTrue(flat.contains("@Override public int line() { return orderLineId.line(); }"), flat);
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

    assertTrue(flat.contains(") implements PetSummaryView, ProtobufMessage {"), flat);
    assertTrue(
        flat.contains("@Override @Nullable public Long version() { return summary.version(); }"),
        flat);
    assertTrue(flat.contains("@Override public String title() { return summary.title(); }"), flat);
  }

  @Test
  void aNullableNestedViewOfAnotherRecordIsAnnotatedOnItsSimpleName() {
    String flat = record(generateShop(shop()), "Holder");

    assertTrue(flat.contains("Outer.@Nullable Inner badge"), flat);
    assertTrue(
        flat.contains(
            "@Nullable public String label() { return badge == null ? null : badge.label(); }"),
        flat);
  }

  @Test
  void aNestedCompositeRequiresASiblingNestedView() {
    String flat = record(generateShop(shop()), "Outer");

    assertTrue(flat.contains("record Sibling("), flat);
    assertTrue(flat.contains(") implements Outer.InnerView, ProtobufMessage {"), flat);
    assertTrue(flat.contains("@Override public String label() { return inner.label(); }"), flat);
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

  // --- the implements clause and unchanged output ---

  @Test
  void aJavaInterfaceComesBeforeTheViewInterfaces() {
    MessageOptions.Builder options = MessageOptions.newBuilder();
    options.addExtension(RecordbufOptions.javaInterface, "com.example.Marker");

    String flat = petSource(generateShop(shop(pet().setOptions(options))));

    assertTrue(
        flat.contains(") implements Marker, PetIdView, PetDataView, ProtobufMessage {"), flat);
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

  @Test
  void theCompositesCompileWithoutWarningsAndReadThroughTheirViews() throws Exception {
    Map<String, String> sources = generate("avro=off", List.of(shop()), SHOP);
    List<JavaFileObject> units = new ArrayList<>();
    sources.forEach((path, content) -> {
      if (path.endsWith(".java")) {
        units.add(compilationUnit(path, content));
      }
    });
    units.add(compilationUnit("e2e/Driver.java", DRIVER));

    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not a JRE) is required for this test");
    var diagnostics = new DiagnosticCollector<JavaFileObject>();
    var fileManager = compiler.getStandardFileManager(diagnostics, null, null);
    fileManager.setLocation(
        StandardLocation.CLASS_PATH,
        Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
            .map(File::new)
            .toList());
    Path classes = Files.createTempDirectory("recordbuf-views");
    boolean ok =
        compiler
            .getTask(
                null,
                fileManager,
                diagnostics,
                List.of("-d", classes.toString(), "-proc:none", "-Xlint:all", "-Xlint:-processing"),
                null,
                units)
            .call();
    assertTrue(ok, "the generated sources must compile:\n" + diagnostics.getDiagnostics());
    assertTrue(
        diagnostics.getDiagnostics().stream()
            .noneMatch(d -> d.getKind() == Diagnostic.Kind.WARNING),
        "the generated sources must compile without warnings:\n" + diagnostics.getDiagnostics());

    Map<?, ?> out;
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {classes.toUri().toURL()},
            CompositeRecordEmissionTest.class.getClassLoader())) {
      out = (Map<?, ?>) loader.loadClass("e2e.Driver").getMethod("run").invoke(null);
    }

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

  private static JavaFileObject compilationUnit(String path, String content) {
    return new SimpleJavaFileObject(URI.create("string:///" + path), JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return content;
      }
    };
  }
}
