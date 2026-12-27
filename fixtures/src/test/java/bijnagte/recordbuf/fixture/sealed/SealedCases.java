package bijnagte.recordbuf.fixture.sealed;

import bijnagte.recordbuf.fixture.golden.GoldenCase;
import bijnagte.recordbuf.fixture.golden.GoldenFormat;
import bijnagte.recordbuf.fixture.identityfar.rec.Far;
import bijnagte.recordbuf.fixture.jackson.JacksonGoldenCases;
import bijnagte.recordbuf.fixture.sealed.rec.BirdPet;
import bijnagte.recordbuf.fixture.sealed.rec.CatPet;
import bijnagte.recordbuf.fixture.sealed.rec.Dog;
import bijnagte.recordbuf.fixture.sealed.rec.DogListing;
import bijnagte.recordbuf.fixture.sealed.rec.DogPet;
import bijnagte.recordbuf.fixture.sealed.rec.DogPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.FarPet;
import bijnagte.recordbuf.fixture.sealed.rec.HorseStable;
import bijnagte.recordbuf.fixture.sealed.rec.HoundCompanion;
import bijnagte.recordbuf.fixture.sealed.rec.Kennel;
import bijnagte.recordbuf.fixture.sealed.rec.LabHound;
import bijnagte.recordbuf.fixture.sealed.rec.MixedHound;
import bijnagte.recordbuf.fixture.sealed.rec.MaybePet;
import bijnagte.recordbuf.fixture.sealed.rec.OnlySizePet;
import bijnagte.recordbuf.fixture.sealed.rec.OtherPet;
import bijnagte.recordbuf.fixture.sealed.rec.Outer;
import bijnagte.recordbuf.fixture.sealed.rec.PebblePet;
import bijnagte.recordbuf.fixture.sealed.rec.Pet;
import bijnagte.recordbuf.fixture.sealed.rec.PlainPetRecord;
import bijnagte.recordbuf.fixture.sealed.rec.Rock;
import bijnagte.recordbuf.fixture.sealed.rec.RockPet;
import bijnagte.recordbuf.fixture.sealed.rec.SeenPet;
import bijnagte.recordbuf.fixture.sealed.rec.Size;
import bijnagte.recordbuf.fixture.sealed.rec.SkuPet;
import bijnagte.recordbuf.fixture.sealed.rec.SkuPetData;
import bijnagte.recordbuf.fixture.sealed.rec.TextPet;
import bijnagte.recordbuf.fixture.sealed.rec.Visit;
import bijnagte.recordbuf.fixture.sealed.rec.WeightPet;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * The golden cases of family {@code sealed}: a value of each record of the sealed messages of {@code
 * sealed.proto}, and of messages that hold one. {@code SealedTwinTest} compares them with the
 * messages without the option.
 */
public final class SealedCases extends JacksonGoldenCases {

  /** The golden family directory of every case here. */
  public static final String FAMILY = "sealed";

  private static final Instant NEW_YEAR = Instant.parse("2026-01-01T00:00:00Z");

  /** The other formats are those of the message without the option: {@link SealedTwinTest} checks it. */
  @Override
  public List<GoldenFormat> formats() {
    return List.of(jackson);
  }

  @Override
  public List<GoldenCase> cases() {
    Far far = Far.builder().text("far").build();
    return List.of(
        lossless("pet-dog", dogPet()),
        lossless("pet-cat", catPet()),
        lossless("pet-text", TextPet.builder().name("T").text("hi").build()),
        lossless("pet-bird", BirdPet.builder().hatched(NEW_YEAR).build()),
        lossless("pet-rock", RockPet.builder().name("R").build()),
        lossless("pet-pebble", PebblePet.builder().name("P").build()),
        lossless("pet-far", FarPet.builder().far(far).build()),
        lossless("pet-sku", SkuPet.builder().name("S").sku("A-1").build()),
        lossless("pet-only-size", OnlySizePet.builder().onlySize(Size.SIZE_BIG).build()),
        lossless("pet-weight", WeightPet.builder().weight(5L).build()),
        lossless("pet-seen", SeenPet.builder().seen(NEW_YEAR).build()),
        lossless("pet-other", OtherPet.builder().name("O").build()),
        lossless("kennel", kennel()),
        lossless("nested", outer()),
        lossless("view", SkuPetData.builder().name("S").sku("A-1").build()),
        lossless("composite-sealed", dogRecord()),
        lossless("composite-plain", plainRecord()),
        lossless("composite-nullable", MaybePet.builder().id("1").data(dogRecord().data()).build()),
        lossless("composite-two-levels", listing()),
        lossless("member-with-views-and-oneof", stable()),
        lossless("sealed-member", labCompanion()),
        lossless("sealed-member-scalar", HoundCompanion.builder().hound(mixed()).build()),
        lossless("sealed-member-other", HoundCompanion.builder().name("H").age(2).build()),
        lossless("member-of-another-oneof", Visit.builder().petId("1").patient(catPet()).build()));
  }

  private GoldenCase lossless(String name, Object record) {
    return build(jacksonLossless(FAMILY, name, record));
  }

  static Dog dog() {
    return Dog.builder().breed("Lab").size(Size.SIZE_BIG).tagNo("T-7").isGood(true).build();
  }

  static DogPet dogPet() {
    return DogPet.builder()
        .name("Rex")
        .tags(List.of("a", "b"))
        .mood(Size.SIZE_SMALL)
        .breed("Lab")
        .size(Size.SIZE_BIG)
        .tagNo("T-7")
        .isGood(true)
        .owner(new Pet.Owner.PersonValue("Ann"))
        .build();
  }

  static CatPet catPet() {
    return CatPet.builder().name("Tom").indoor(true).size("huge").build();
  }

  static Kennel kennel() {
    return Kennel.builder()
        .first(dogPet())
        .pets(List.of(catPet(), OtherPet.builder().name("O").build()))
        .byName(Map.of("k", dogPet()))
        .build();
  }

  private static Outer outer() {
    return Outer.builder()
        .inner(Outer.Leafy.builder().fit(Outer.Inner.Size.SIZE_XL).count(3).build())
        .build();
  }

  static HoundCompanion labCompanion() {
    return HoundCompanion.builder()
        .name("Rex")
        .hound(LabHound.builder().age(3).favoriteToy("ball").build())
        .build();
  }

  private static MixedHound mixed() {
    return MixedHound.builder().mixed("terrier").build();
  }

  static DogPetRecord dogRecord() {
    return DogPetRecord.builder().id("1").name("Rex").breed("Lab").build();
  }

  static PlainPetRecord plainRecord() {
    return PlainPetRecord.builder().id("1").name("Rex").kind(dog()).build();
  }

  static DogListing listing() {
    return DogListing.builder().id("1").price(5).name("Rex").breed("Lab").build();
  }

  static HorseStable stable() {
    return HorseStable.builder()
        .label("north")
        .height(170)
        .metal("iron")
        .coat(Rock.builder().build())
        .build();
  }
}
