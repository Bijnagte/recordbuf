package bijnagte.recordbuf.fixture.inline;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.identityfar.rec.Far;
import bijnagte.recordbuf.fixture.inline.rec.Blob;
import bijnagte.recordbuf.fixture.inline.rec.Names;
import bijnagte.recordbuf.fixture.inline.rec.SimilarNames;
import bijnagte.recordbuf.fixture.inline.rec.Body;
import bijnagte.recordbuf.fixture.inline.rec.Smooth;
import bijnagte.recordbuf.fixture.inline.rec.Sale;
import bijnagte.recordbuf.fixture.inline.rec.NestedPet;
import bijnagte.recordbuf.fixture.inline.rec.Kennel;
import bijnagte.recordbuf.fixture.inline.rec.House;
import bijnagte.recordbuf.fixture.inline.rec.Faraway;
import bijnagte.recordbuf.fixture.inline.rec.Bird;
import bijnagte.recordbuf.fixture.inline.rec.Boat;
import bijnagte.recordbuf.fixture.inline.rec.Cat;
import bijnagte.recordbuf.fixture.inline.rec.Curl;
import bijnagte.recordbuf.fixture.inline.rec.Dog;
import bijnagte.recordbuf.fixture.inline.rec.Horse;
import bijnagte.recordbuf.fixture.inline.rec.Listing;
import bijnagte.recordbuf.fixture.inline.rec.MaybePet;
import bijnagte.recordbuf.fixture.inline.rec.Owner;
import bijnagte.recordbuf.fixture.inline.rec.Pet;
import bijnagte.recordbuf.fixture.inline.rec.PetRecord;
import bijnagte.recordbuf.fixture.inline.rec.Rock;
import bijnagte.recordbuf.fixture.inline.rec.Shoes;
import bijnagte.recordbuf.fixture.inline.rec.Size;
import bijnagte.recordbuf.fixture.inline.rec.Stable;
import bijnagte.recordbuf.fixture.inline.rec.Text;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The golden cases of family {@code inline}: the messages of {@code inline_oneof.proto}, whose
 * oneofs have the fields of a message member beside the discriminator in Jackson JSON. Every other
 * format has the member nested, as for any oneof.
 */
public final class InlineOneofCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "inline";

  /** The option changes JSON only. */
  @Override
  public List<GoldenFormat> formats() {
    return List.of(jackson);
  }

  @Override
  public List<GoldenCase> cases() {
    return List.of(
        build(jacksonLossless(FAMILY, "pet-dog", pet(dog()))),
        build(jacksonLossless(FAMILY, "pet-cat", pet(cat()))),
        build(jacksonLossless(FAMILY, "pet-text", pet(Text.builder().text("hi").build()))),
        build(jacksonLossless(FAMILY, "pet-rock", pet(Rock.builder().build()))),
        build(jacksonLossless(FAMILY, "pet-far", pet(new Pet.Kind.FarValue(far())))),
        build(jacksonLossless(FAMILY, "pet-sku", pet(new Pet.Kind.SkuValue("A-1")))),
        build(jacksonLossless(FAMILY, "pet-only-size", pet(Size.SIZE_SMALL))),
        build(jacksonLossless(FAMILY, "pet-bird", pet(bird()))),
        build(jacksonLossless(FAMILY, "nested-dog", nested(dog()))),
        build(jacksonLossless(FAMILY, "nested-cat", nested(cat()))),
        build(jacksonLossless(FAMILY, "nested-bird", nested(bird()))),
        build(jacksonLossless(FAMILY, "nested-rock", nested(Rock.builder().build()))),
        build(jacksonLossless(FAMILY, "nested-far", nested(new NestedPet.Kind.FarValue(far())))),
        build(jacksonLossless(FAMILY, "nested-sku", nested(new NestedPet.Kind.SkuValue("A-1")))),
        build(jacksonLossless(FAMILY, "kennel", kennel())),
        build(jacksonLossless(FAMILY, "owner-of-a-house", ownerOfAHouse())),
        build(jacksonLossless(FAMILY, "faraway", faraway(new Faraway.Place.FarValue(far())))),
        build(
            jacksonLossless(
                FAMILY, "faraway-remark", faraway(new Faraway.Place.RemarkValue("near")))),
        build(jacksonLossless(FAMILY, "view", petRecord().data())),
        build(jacksonLossless(FAMILY, "view-of-a-view", listing().offer())),
        build(jacksonLossless(FAMILY, "two-views", sale())),
        build(jacksonLossless(FAMILY, "names", names())),
        build(jacksonLossless(FAMILY, "similar-names", similarNames())),
        build(jacksonLossless(FAMILY, "member-smooth", smooth())),
        build(jacksonLossless(FAMILY, "member-beside-one-with-views", stableDog())),
        build(jacksonLossless(FAMILY, "pet-none", Pet.builder().name("Rex").build())),
        build(jacksonLossless(FAMILY, "owner", owner())),
        build(jacksonLossless(FAMILY, "composite-required", petRecord())),
        build(jacksonLossless(FAMILY, "composite-nullable", maybePet())),
        build(
            jacksonLossless(
                FAMILY, "composite-nullable-absent", MaybePet.builder().id("1").build())),
        build(jacksonLossless(FAMILY, "composite-two-levels", listing())),
        build(jacksonLossless(FAMILY, "member-with-views-and-oneof", stable())));
  }

  static Pet pet(Pet.Kind kind) {
    return Pet.builder().name("Rex").kind(kind).build();
  }

  static Dog dog() {
    return Dog.builder()
        .breed("Lab")
        .size(Size.SIZE_BIG)
        .tagNo("T-7")
        .chip(UUID.fromString("6f1c2a4e-8b3d-4e5f-9a10-112233445566"))
        .build();
  }

  static Cat cat() {
    return Cat.builder().indoor(true).size("huge").build();
  }

  static Far far() {
    return Far.builder().text("far").build();
  }

  private static Bird bird() {
    return Bird.builder().hatched(Instant.parse("2026-01-01T00:00:00Z")).build();
  }

  private static NestedPet nested(NestedPet.Kind kind) {
    return NestedPet.builder().name("Rex").kind(kind).build();
  }

  private static Kennel kennel() {
    return Kennel.builder()
        .pets(List.of(pet(dog()), pet(cat())))
        .byName(Map.of("rock", pet(Rock.builder().build())))
        .build();
  }

  private static Owner ownerOfAHouse() {
    return Owner.builder()
        .kind(dog())
        .home(House.builder().street("Main").build())
        .note(new Owner.Note.MemoValue("m"))
        .build();
  }

  private static Faraway faraway(Faraway.Place place) {
    return Faraway.builder().place(place).build();
  }

  private static Sale sale() {
    return Sale.builder()
        .name("Rex")
        .kind(dog())
        .method(Text.builder().text("4111").build())
        .build();
  }

  static Names names() {
    return Names.builder()
        .name("Rex")
        .kind(dog())
        .unknown(Blob.builder().data("d").carrier("u").user("me").build())
        .build();
  }

  private static SimilarNames similarNames() {
    return SimilarNames.builder()
        .home(Boat.builder().berths(4).build())
        .homeFields(new SimilarNames.HomeFields.YValue("y"))
        .build();
  }

  private static Horse smooth() {
    return Horse.builder().height(150).coat(Smooth.builder().shiny(true).build()).build();
  }

  private static Stable stableDog() {
    return Stable.builder().label("south").animal(dog()).build();
  }

  private static Owner owner() {
    return Owner.builder()
        .kind(cat())
        .home(Boat.builder().berths(4).build())
        .note(Text.builder().text("nested").build())
        .build();
  }

  static PetRecord petRecord() {
    return PetRecord.builder().id("1").name("Rex").kind(dog()).build();
  }

  static MaybePet maybePet() {
    return MaybePet.builder().id("1").name("Tom").kind(cat()).build();
  }

  static Listing listing() {
    return Listing.builder().id("1").price(5).name("Rex").kind(dog()).build();
  }

  static Stable stable() {
    return Stable.builder()
        .label("north")
        .animal(
            Horse.builder()
                .body(Body.builder().height(170).build())
                .shoes(Shoes.builder().metal("iron").build())
                .coat(Curl.builder().radius(3).build())
                .build())
        .build();
  }
}
