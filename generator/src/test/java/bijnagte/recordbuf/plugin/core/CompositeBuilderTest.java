package bijnagte.recordbuf.plugin.core;

import static bijnagte.recordbuf.plugin.core.ViewSchemas.compileAndRun;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.field;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.flat;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.generateShop;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.message;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.oneLine;
import static bijnagte.recordbuf.plugin.core.ViewSchemas.shop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;

/**
 * U4 of the message view composition plan: a composite's builder takes whole views and a flat
 * setter for every leaf of its view tree (R13, R31). A leaf setter edits a lazy sub-builder of its
 * view, started from the view set so far (KTD5), and a view nobody touched stays null, so a {@code
 * not_null} one still reports its construction violation (R12).
 */
@SuppressWarnings("BadImport")
class CompositeBuilderTest {

  /**
   * {@code Wide} flattens the required {@code PetData} beside 17 plain fields: more than {@link
   * CodecTraits#CHUNK_SLOTS} slots, so it decodes through the builder carrier.
   */
  private static DescriptorProto.Builder wide() {
    DescriptorProto.Builder wide = message("Wide", flat("data", 1, "PetData", true));
    for (int n = 2; n <= 18; n++) {
      wide.addField(field("f" + n, n, Type.TYPE_INT32));
    }
    return wide;
  }

  private static FileDescriptorProto shopWithWide() {
    return shop().toBuilder().addMessageType(wide()).build();
  }

  /** The generated record {@code shop.<name>} of the shop file with {@code Wide}, on one line. */
  private static String record(String name) {
    String source = generateShop(shopWithWide()).get("shop/" + name + ".java");
    assertNotNull(source, "no " + name);
    return oneLine(source);
  }

  // --- the emitted surface ---

  @Test
  void aWholeViewSetterReplacesTheViewAndDropsItsSubBuilder() {
    String flat = record("Pet");

    assertTrue(
        flat.contains(
            "public Builder data(@Nullable PetData data) {"
                + " Unknowns.viewMemberSet(this.jsonExtras, this.data, null); this.data = data;"
                + " this.dataBuilder = null; return this; }"),
        flat);
  }

  @Test
  void aLeafSetterSetsTheLeafOnTheViewsSubBuilder() {
    String flat = record("Pet");

    assertTrue(
        flat.contains(
            "public Builder name(String name) { dataBuilder().name(name); return this; }"),
        flat);
    assertTrue(
        flat.contains("public Builder id(String id) { petIdBuilder().id(id); return this; }"),
        flat);
    assertTrue(
        flat.contains(
            "public Builder addedAt(long addedAt) { metadataBuilder().addedAt(addedAt);"
                + " return this; }"),
        flat);
    assertTrue(
        flat.contains(
            "public Builder kind(@Nullable Kind kind) {"
                + " Unknowns.viewMemberSet(this.jsonExtras, this.data, \"kind\");"
                + " dataBuilder().kind(kind);"
                + " return this; }"),
        flat);
  }

  @Test
  void theSubBuilderStartsFromTheViewSetSoFar() {
    String flat = record("Pet");

    assertTrue(
        flat.contains(
            "private PetData.Builder dataBuilder() { if (dataBuilder == null) { dataBuilder ="
                + " data == null ? PetData.builder() : data.toBuilder(); } return dataBuilder; }"),
        flat);
  }

  @Test
  void buildPrefersTheSubBuilderOverTheStoredView() {
    String flat = record("Pet");

    assertTrue(
        flat.contains(
            "return new Pet( petIdBuilder == null ? petId : petIdBuilder.build(),"
                + " dataBuilder == null ? data : dataBuilder.build(),"
                + " metadataBuilder == null ? metadata : metadataBuilder.build(),"),
        flat);
  }

  @Test
  void aViewOfAViewDelegatesToTheInnerViewsOwnLeafSetter() {
    String flat = record("OrderLine");

    assertTrue(
        flat.contains(
            "public Builder order(String order) { orderLineIdBuilder().order(order);"
                + " return this; }"),
        flat);
  }

  @Test
  void aBuilderWithoutFlattenedFieldsHasNoSubBuilder() {
    String flat = record("PetData");

    assertFalse(flat.contains("Builder()."), flat);
    assertTrue(flat.contains("return new PetData(name, legs, kind,"), flat);
  }

  // --- compiled and run ---

  /** Builds composites through their flat leaf setters and reports what they hold. */
  private static final String DRIVER =
"""
      package e2e;

      import bijnagte.recordbuf.runtime.validation.RecordViolationException;
      import java.util.Arrays;
      import java.util.LinkedHashMap;
      import java.util.Map;
import java.util.Objects;
      import shop.Holder;
      import shop.Listing;
      import shop.OrderLine;
      import shop.Outer;
      import shop.Pet;
      import shop.PetData;
      import shop.PetId;
      import shop.PetMetadata;
      import shop.Wide;

      public final class Driver {
        private Driver() {}

        public static Map<String, Object> run() throws Exception {
          Map<String, Object> out = new LinkedHashMap<>();
          PetId id = PetId.builder().id("p1").build();

          Pet pet = Pet.builder().name("Rex").petId(id).build();
          out.put("ae2Name", pet.data().name());
          out.put("ae2PetIdIsId", pet.petId().equals(id));
          out.put("untouchedMetadata", String.valueOf(pet.metadata()));

          PetData original = PetData.builder().name("Rex").legs(4).build();
          Pet edited = Pet.builder().petId(id).data(original).legs(3).build();
          out.put("editedLegs", edited.legs());
          out.put("editedName", edited.name());
          out.put("originalLegs", original.legs());
          Pet replaced = Pet.builder().petId(id).name("Gone").data(original).build();
          out.put("wholeAfterLeafIsTheWhole", replaced.data() == original);

          Pet sku = Pet.builder().petId(id).kind(new PetData.Kind.SkuValue("S-1")).build();
          out.put("kind", sku.data().kind());

          try {
            Pet.builder().petId(id).build();
            out.put("missingData", "built");
          } catch (RecordViolationException e) {
            out.put("missingData", e.getMessage());
          }

          Pet added = pet.toBuilder().addedAt(7L).build();
          out.put("addedAt", added.addedAt());
          out.put("addedVersion", added.version());

          byte[] bytes = original.toByteArray();
          byte[] withUnknown = Arrays.copyOf(bytes, bytes.length + 3);
          withUnknown[bytes.length] = (byte) 0x98; // field 99, varint
          withUnknown[bytes.length + 1] = 0x06;
          withUnknown[bytes.length + 2] = 0x01;
          PetData unknownData = PetData.fromBytes(withUnknown);
          Pet full =
              Pet.builder()
                  .petId(id)
                  .data(unknownData)
                  .metadata(PetMetadata.builder().addedAt(1L).version(2L).build())
                  .build();
          out.put("viewUnknowns", unknownData.unknownFields().fields().size());
          out.put("toBuilderRoundTrips", full.toBuilder().build().equals(full));
          out.put(
              "leafEditKeepsViewUnknowns",
              full.toBuilder().legs(9).build().data().unknownFields()
                  .equals(unknownData.unknownFields()));

          OrderLine line = OrderLine.builder().order("o1").line(2).quantity(5).build();
          out.put("nestedOrder", line.orderLineId().orderId().order());
          out.put("nestedLine", line.line());
          OrderLine relined = line.toBuilder().order("o2").build();
          out.put("relinedOrder", relined.order());
          out.put("relinedLine", relined.line());

          Listing listing = Listing.builder().addedAt(5L).title("t").build();
          out.put("listingAddedAt", listing.addedAt());
          out.put("listingTitle", listing.title());
          out.put("holderLabel", Holder.builder().label("h").build().label());
          out.put("outerLabel", Outer.builder().label("o").build().label());
          out.put("siblingLabel", Outer.Sibling.builder().label("s").other("x").build().label());

          Wide wide = Wide.builder().name("W").legs(2).f18(18).build();
          Wide back = Wide.fromBytes(wide.toByteArray());
          out.put("wideRoundTrips", back.equals(wide));
          out.put("wideName", back.name());
          return out;
        }
      }
""";

  @Test
  void compositeBuildersCompileWithoutWarningsAndSetLeavesThroughTheirViews() throws Exception {
    Map<String, String> sources = generateShop(shopWithWide());
    assertTrue(
        Objects.requireNonNull(sources.get("shop/Wide.java")).contains("decodeCarrier"),
        "Wide decodes through the builder carrier");

    Map<?, ?> out = compileAndRun(sources, DRIVER);

    assertEquals("Rex", out.get("ae2Name"));
    assertEquals(true, out.get("ae2PetIdIsId"));
    assertEquals("null", out.get("untouchedMetadata"));
    assertEquals(3, out.get("editedLegs"));
    assertEquals("Rex", out.get("editedName"));
    assertEquals(4, out.get("originalLegs"));
    assertEquals(true, out.get("wholeAfterLeafIsTheWhole"));
    Object kind = Objects.requireNonNull(out.get("kind"));
    assertEquals("shop.PetData$Kind$SkuValue", kind.getClass().getName());
    assertTrue(kind.toString().contains("S-1"), kind.toString());
    assertTrue(String.valueOf(out.get("missingData")).contains("data"), out.toString());
    assertEquals(7L, out.get("addedAt"));
    assertEquals(0L, out.get("addedVersion"));
    assertEquals(1, out.get("viewUnknowns"));
    assertEquals(true, out.get("toBuilderRoundTrips"));
    assertEquals(true, out.get("leafEditKeepsViewUnknowns"));
    assertEquals("o1", out.get("nestedOrder"));
    assertEquals(2, out.get("nestedLine"));
    assertEquals("o2", out.get("relinedOrder"));
    assertEquals(2, out.get("relinedLine"));
    assertEquals(5L, out.get("listingAddedAt"));
    assertEquals("t", out.get("listingTitle"));
    assertEquals("h", out.get("holderLabel"));
    assertEquals("o", out.get("outerLabel"));
    assertEquals("s", out.get("siblingLabel"));
    assertEquals(true, out.get("wideRoundTrips"));
    assertEquals("W", out.get("wideName"));
  }
}
