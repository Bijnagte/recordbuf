package bijnagte.recordbuf.fixture.sealed;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.golden.format.ProtobufBinaryFormat;
import bijnagte.recordbuf.fixture.sealed.rec.BirdPet;
import bijnagte.recordbuf.fixture.sealed.rec.BodyView;
import bijnagte.recordbuf.fixture.sealed.rec.Cat;
import bijnagte.recordbuf.fixture.sealed.rec.CatPet;
import bijnagte.recordbuf.fixture.sealed.rec.CatPetData;
import bijnagte.recordbuf.fixture.sealed.rec.CatPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Dog;
import bijnagte.recordbuf.fixture.sealed.rec.DogListing;
import bijnagte.recordbuf.fixture.sealed.rec.DogOffer;
import bijnagte.recordbuf.fixture.sealed.rec.DogPet;
import bijnagte.recordbuf.fixture.sealed.rec.DogPetData;
import bijnagte.recordbuf.fixture.sealed.rec.DogPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.HorseStable;
import bijnagte.recordbuf.fixture.sealed.rec.HorseView;
import bijnagte.recordbuf.fixture.sealed.rec.OnlySizePet;
import bijnagte.recordbuf.fixture.sealed.rec.OtherPet;
import bijnagte.recordbuf.fixture.sealed.rec.OtherPetData;
import bijnagte.recordbuf.fixture.sealed.rec.OtherPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Outer;
import bijnagte.recordbuf.fixture.sealed.rec.PebblePet;
import bijnagte.recordbuf.fixture.sealed.rec.Pet;
import bijnagte.recordbuf.fixture.sealed.rec.PetData;
import bijnagte.recordbuf.fixture.sealed.rec.PetDataView;
import bijnagte.recordbuf.fixture.sealed.rec.PetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.PlainPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Rock;
import bijnagte.recordbuf.fixture.sealed.rec.RockPet;
import bijnagte.recordbuf.fixture.sealed.rec.Size;
import bijnagte.recordbuf.fixture.sealed.rec.SkuPet;
import bijnagte.recordbuf.fixture.sealed.rec.SkuPetData;
import bijnagte.recordbuf.fixture.sealed.rec.SeenPet;
import bijnagte.recordbuf.fixture.sealed.rec.TextPet;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import org.junit.jupiter.api.Test;

/** The Java types of the sealed messages, and what the wire makes of them. */
class SealedTest {

  private static final ProtobufBinaryFormat WIRE = new ProtobufBinaryFormat();

  private static Pet read(byte[] bytes) throws Exception {
    return (Pet) WIRE.deserialize(bytes, Pet.class);
  }

  private static byte[] bytes(Writer writer) throws Exception {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    CodedOutputStream out = CodedOutputStream.newInstance(bytes);
    writer.write(out);
    out.flush();
    return bytes.toByteArray();
  }

  private interface Writer {
    void write(CodedOutputStream out) throws Exception;
  }

  private static String describe(PetData pet) {
    return switch (pet) {
      case DogPetData d -> d.name() + ", a " + d.breed();
      case CatPetData c -> c.indoor() ? "indoor" : "outdoor";
      case OtherPetData o -> "no known kind of " + o.name();
      case SkuPetData s -> s.sku();
    };
  }

  @Test
  void aSwitchNeedsNoDefault() {
    assertEquals("Rex, a Lab", describe(SealedCases.dogRecord().data()));
    assertEquals("no known kind of x", describe(OtherPetData.builder().name("x").build()));
  }

  @Test
  void aRecordHasTheFieldsOfItsMember() {
    DogPet pet = SealedCases.dogPet();

    assertEquals("Lab", pet.breed());
    assertEquals(Size.SIZE_BIG, pet.size());
    assertTrue(pet.isGood());
    assertEquals(SealedCases.dog(), pet.dog());
    assertEquals(pet.dog(), pet.kind());
  }

  @Test
  void aFieldWithTheNameOfTheMemberKeepsIt() {
    TextPet pet = TextPet.builder().text("hi").build();

    assertEquals("hi", pet.text());
    assertEquals("hi", pet.textValue().text());
  }

  @Test
  void aBuilderStartsFromAnEmptyMember() {
    assertEquals(Dog.builder().build(), DogPet.builder().name("Rex").build().dog());
    assertEquals(Rock.builder().build(), RockPet.builder().build().rock());
    assertEquals("", SkuPet.builder().build().sku());
    assertEquals(Size.SIZE_UNSET, OnlySizePet.builder().build().onlySize());
  }

  @Test
  void whatTheMemberRequiresIsReported() {
    RecordViolationException e =
        assertThrows(RecordViolationException.class, () -> BirdPet.builder().build());
    assertTrue(String.valueOf(e.getMessage()).contains("hatched"), e.getMessage());
    assertThrows(
        IllegalStateException.class,
        () -> SeenPet.builder().build());
  }

  @Test
  void aBuilderChangesTheMemberInParts() {
    DogPet pet = SealedCases.dogPet();

    DogPet poodle = pet.toBuilder().breed("Poodle").build();
    assertEquals("Poodle", poodle.breed());
    assertEquals("T-7", poodle.tagNo());
    assertEquals("Rex", poodle.name());

    Dog plain = Dog.builder().breed("x").build();
    assertEquals(plain, pet.toBuilder().breed("lost").dog(plain).build().dog());
    assertEquals("y", pet.toBuilder().dog(plain).breed("y").build().breed());
  }

  @Test
  void aValueOfAnyKindIsChangedWithoutKnowingIt() {
    for (Pet pet : new Pet[] {SealedCases.dogPet(), SealedCases.catPet(), OtherPet.builder().build()}) {
      Pet renamed = pet.toBuilder().name("Max").build();

      assertSame(pet.getClass(), renamed.getClass());
      assertEquals("Max", renamed.name());
      assertEquals(pet.kind(), renamed.kind());
    }
  }

  @Test
  void theKindMakesTheRecord() {
    assertInstanceOf(CatPet.class, Pet.builder().kind(SealedCases.catPet().cat()).build());
    assertInstanceOf(OtherPet.class, Pet.builder().build());
    assertInstanceOf(SkuPet.class, Pet.builder().kind(new Pet.Kind.SkuValue("A")).build());
    // Two members of one type are told apart by their case.
    Rock rock = Rock.builder().build();
    assertInstanceOf(PebblePet.class, Pet.builder().kind(new Pet.Kind.PebbleValue(rock)).build());
    assertInstanceOf(RockPet.class, Pet.builder().kind(new Pet.Kind.RockValue(rock)).build());
  }

  @Test
  void theKindCanBeReplaced() {
    Cat cat = Cat.builder().indoor(true).build();
    Pet pet = SealedCases.dogPet();

    CatPet changed = assertInstanceOf(CatPet.class, pet.toBuilder().kind(cat).build());
    assertEquals("Rex", changed.name());
    assertEquals(cat, changed.cat());
    assertInstanceOf(OtherPet.class, pet.toBuilder().kind(null).build());
    assertInstanceOf(CatPet.class, Pet.builder(pet).kind(cat).build());

    DogPet.Builder typed = SealedCases.dogPet().toBuilder();
    assertInstanceOf(CatPet.class, typed.kind(cat).name("Tom").build());
    assertThrows(IllegalStateException.class, typed::build);
  }

  @Test
  void noKindAndAnUnknownOneAreTheOtherRecord() throws Exception {
    byte[] none = bytes(out -> out.writeString(1, "x"));
    byte[] fish =
        bytes(out -> {
          out.writeString(1, "x");
          out.writeString(99, "scales");
        });

    assertEquals(OtherPet.builder().name("x").build(), read(none));
    OtherPet other = assertInstanceOf(OtherPet.class, read(fish));
    assertNull(other.kind());
    assertArrayEquals(fish, WIRE.serialize(other));
  }

  @Test
  void unknownFieldsOfTheMemberStayInIt() throws Exception {
    byte[] dog =
        bytes(out -> {
          out.writeString(1, "Lab");
          out.writeInt32(77, 5);
        });
    byte[] pet =
        bytes(out -> {
          out.writeString(1, "Rex");
          out.writeByteArray(2, dog);
        });

    DogPet read = assertInstanceOf(DogPet.class, read(pet));

    assertTrue(read.unknownFields().isEmpty());
    assertTrue(!read.dog().unknownFields().isEmpty());
    assertArrayEquals(pet, WIRE.serialize(read));
    assertArrayEquals(pet, WIRE.serialize(read.toBuilder().build()));
  }

  @Test
  void anUnknownNumberOfAnEnumMemberIsKept() throws Exception {
    byte[] bytes =
        bytes(out -> {
          out.writeString(1, "x");
          out.writeEnum(9, 42);
        });

    OtherPet other = assertInstanceOf(OtherPet.class, read(bytes));
    assertArrayEquals(bytes, WIRE.serialize(other));
    assertEquals(1, other.unknowns().size());
    // A known member takes its place.
    Pet small = other.toBuilder().kind(Size.SIZE_SMALL).build();
    assertInstanceOf(OnlySizePet.class, small);
    assertTrue(small.unknownFields().isEmpty());
  }

  @Test
  void namesFromTheOptionAndNestedTypes() {
    Outer.Leafy leafy = Outer.Leafy.builder().fit(Outer.Inner.Size.SIZE_XL).count(3).build();
    Outer.Inner inner = Outer.builder().inner(leafy).build().inner();

    assertSame(leafy, inner);
    assertEquals(Outer.Leaf.builder().count(3).build(), leafy.leaf());
    assertInstanceOf(Outer.NoInner.class, Outer.Inner.builder().build());
    // The member's enum has the name of one that the message nests.
    assertEquals(Size.SIZE_BIG, Outer.DogInner.builder().size(Size.SIZE_BIG).build().size());
  }

  @Test
  void aSealedCompositeHoldsTheRecordOfItsView() throws Exception {
    DogPetRecord record = SealedCases.dogRecord();

    DogPetData data = record.data();
    assertEquals("Lab", data.breed());
    assertEquals("Lab", record.breed());
    assertEquals(data.dog(), record.dog());
    assertEquals("Rex", record.name());
    PetDataView view = record;
    assertSame(data, view.toPetData());

    PetRecord same = (PetRecord) WIRE.deserialize(WIRE.serialize(record), PetRecord.class);
    assertEquals(record, same);
    PetRecord cat = same.toBuilder().kind(Cat.builder().build()).name("Tom").build();
    assertEquals("Tom", assertInstanceOf(CatPetRecord.class, cat).data().name());
    assertEquals("Lab", record.toBuilder().name("Max").build().breed());
    assertEquals(
        "Pug",
        record.toBuilder().data(DogPetData.builder().breed("Pug").build()).build().breed());
  }

  @Test
  void aSealedCompositeWithoutItsViewIsReported() {
    Exception e =
        assertThrows(
            Exception.class,
            () -> WIRE.deserialize(bytes(out -> out.writeString(1, "1")), PetRecord.class));
    Throwable cause = e;
    while (cause.getCause() != null) {
      cause = cause.getCause();
    }
    assertInstanceOf(RecordViolationException.class, cause);
    assertInstanceOf(
        OtherPetRecord.class, PetRecord.builder().id("1").name("x").build());
  }

  @Test
  void aCompositeThatIsNotSealedHoldsTheView() {
    PlainPetRecord record = SealedCases.plainRecord();

    assertInstanceOf(DogPetData.class, record.data());
    PlainPetRecord cat = record.toBuilder().kind(Cat.builder().indoor(true).build()).build();
    assertInstanceOf(CatPetData.class, cat.data());
    assertEquals("Rex", cat.name());
  }

  @Test
  void aViewSealedAtEveryLevel() {
    DogListing listing = SealedCases.listing();

    DogOffer offer = listing.offer();
    assertEquals("Lab", offer.data().breed());
    assertEquals("Lab", listing.dog().breed());
    assertEquals(5, listing.price());
    assertEquals(9, listing.toBuilder().price(9).build().offer().price());
  }

  @Test
  void aKeyDropsTheCarriers() throws Exception {
    byte[] bytes =
        bytes(out -> {
          out.writeString(1, "x");
          out.writeInt32(50, 1);
        });
    PetData data = (PetData) WIRE.deserialize(bytes, PetData.class);

    assertEquals(OtherPetData.builder().name("x").build(), data.toKey());
    PetData key = data.toKey();
    assertSame(key, key.toKey());
  }

  @Test
  void theInterfacesOfTheMemberAreThoseOfTheRecord() {
    HorseStable stable = SealedCases.stable();

    HorseView horse = stable;
    BodyView body = stable;
    assertEquals(170, body.height());
    assertEquals(stable.horse(), horse.toHorse());
    assertEquals("iron", stable.metal());
    assertNull(HorseStable.builder().height(1).build().metal());
  }
}
