package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Address;
import bijnagte.recordbuf.fixture.validation.rec.Elements;
import bijnagte.recordbuf.fixture.validation.rec.Plain;
import bijnagte.recordbuf.fixture.validation.rec.Uniques;
import bijnagte.recordbuf.runtime.Bytes;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.lang.annotation.Annotation;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The Jakarta Bean Validation output of {@code validation.proto}: structural reflection on the
 * generated record components, the unconstrained {@link Plain} control, and Hibernate Validator
 * running the generated constraints against built records (good, bad, and absent-message cases).
 */
class ConstraintAnnotationTest {

  private static ValidatorFactory factory;
  private static Validator validator;

  @BeforeAll
  static void startValidator() {
    factory = Validation.buildDefaultValidatorFactory();
    validator = factory.getValidator();
  }

  @AfterAll
  static void closeValidator() {
    factory.close();
  }

  // --- structure ---

  @Test
  void stringComponentCarriesNotBlankAndSizeBounds() {
    RecordComponent name = component(Account.class, "name");

    assertNotNull(annotation(name, NotBlank.class));
    Size size = annotation(name, Size.class);
    assertEquals(1, size.min());
    assertEquals(32, size.max());
  }

  @Test
  void emailComponentCarriesEmail() {
    assertNotNull(annotation(component(Account.class, "email"), Email.class));
  }

  @Test
  void patternComponentCarriesRegexpWithEscapesAndFlags() {
    Pattern pattern = annotation(component(Account.class, "code"), Pattern.class);

    assertEquals("^[A-Z]{3}\\d$", pattern.regexp());
    assertArrayEquals(new Pattern.Flag[] {Pattern.Flag.CASE_INSENSITIVE}, pattern.flags());
  }

  @Test
  void intComponentCarriesMinAndMax() {
    RecordComponent age = component(Account.class, "age");

    assertEquals(0L, annotation(age, Min.class).value());
    assertEquals(150L, annotation(age, Max.class).value());
  }

  @Test
  void longComponentCarriesPositive() {
    assertNotNull(annotation(component(Account.class, "balance"), Positive.class));
  }

  @Test
  void timestampComponentCarriesPastAndNotNull() {
    RecordComponent born = component(Account.class, "born");

    assertNotNull(annotation(born, Past.class));
    assertNotNull(annotation(born, NotNull.class));
    assertNull(annotation(born, Future.class));
  }

  @Test
  void messageComponentCarriesValidAndNotNull() {
    RecordComponent address = component(Account.class, "address");

    assertNotNull(annotation(address, Valid.class));
    assertNotNull(annotation(address, NotNull.class));
  }

  @Test
  void repeatedComponentCarriesNotEmptyAndSize() {
    RecordComponent tags = component(Account.class, "tags");

    assertNotNull(annotation(tags, NotEmpty.class));
    Size size = annotation(tags, Size.class);
    assertEquals(0, size.min());
    assertEquals(5, size.max());
  }

  @Test
  void repeatedMessageAndMapComponentsCarryValid() {
    assertNotNull(annotation(component(Account.class, "others"), Valid.class));
    assertNotNull(annotation(component(Account.class, "byKind"), Valid.class));
  }

  @Test
  void oneofMemberConstraintSitsOnItsWrapperValueComponent() {
    RecordComponent phone = component(Account.Contact.PhoneValue.class, "value");
    RecordComponent handle = component(Account.Contact.HandleValue.class, "value");

    assertNotNull(annotation(phone, NotBlank.class));
    assertTrue(jakartaAnnotations(handle).isEmpty());
    assertNotNull(annotation(component(Account.class, "contact"), Valid.class));
  }

  @Test
  void addressStreetCarriesNotBlank() {
    assertNotNull(annotation(component(Address.class, "street"), NotBlank.class));
  }

  @Test
  void unconstrainedMessageCarriesNoJakartaAnnotation() {
    for (RecordComponent c : Plain.class.getRecordComponents()) {
      assertTrue(jakartaAnnotations(c).isEmpty(), c.getName());
    }
    for (var accessorOrField : Plain.class.getDeclaredFields()) {
      assertTrue(
          Arrays.stream(accessorOrField.getAnnotations())
              .noneMatch(a -> a.annotationType().getName().startsWith("jakarta.validation")),
          accessorOrField.getName());
    }
  }

  // --- Hibernate Validator ---

  @Test
  void validAccountHasNoViolations() {
    assertTrue(validator.validate(validAccount().build()).isEmpty());
  }

  @Test
  void badAccountReportsEveryViolatedPath() {
    Address bad = address("  ");
    Account account =
        validAccount()
            .name("  ")
            .email("not-an-email")
            .code("ab")
            .age(200)
            .balance(-1)
            .born(Instant.now().plusSeconds(3600))
            .address(bad)
            .tags(List.of())
            .others(List.of(bad))
            .byKind(Map.of("x", bad))
            .contact(new Account.Contact.PhoneValue(""))
            .build();

    assertEquals(
        new TreeSet<>(
            Set.of(
                "name",
                "email",
                "code",
                "age",
                "balance",
                "born",
                "address.street",
                "tags",
                "others[0].street",
                "byKind[x].street",
                "contact.value")),
        paths(account));
  }

  @Test
  void elementConstraintsReportTheElementTheyFailOn() {
    Elements bad =
        Elements.builder()
            .emails(List.of("ada@example.com", "nope"))
            .scores(List.of(0, 101))
            .visits(List.of(Instant.now().plusSeconds(3600)))
            .stock(Map.of("k1", 0L))
            .places(Map.of("x", address(" ")))
            .build();

    assertEquals(
        Set.of(
            "emails[1].<list element>",
            "scores[1].<list element>",
            "visits[0].<list element>",
            "stock<K>[k1].<map key>",
            "stock[k1].<map value>",
            "places<K>[x].<map key>",
            "places[x].street"),
        paths(bad));
  }

  @Test
  void validElementsHaveNoViolations() {
    Elements good =
        Elements.builder()
            .emails(List.of("ada@example.com"))
            .scores(List.of(0, 100))
            .visits(List.of(Instant.EPOCH))
            .stock(Map.of("Apples", 1L))
            .places(Map.of("home", address("1 Main")))
            .build();

    assertTrue(validator.validate(good).isEmpty());
    assertTrue(validator.validate(Elements.builder().build()).isEmpty());
  }

  @Test
  void equalElementsViolateUniqueItems() {
    Uniques bad =
        Uniques.builder()
            .tags(List.of("a", "b", "a"))
            .scores(List.of(1, 1))
            .chips(List.of(Bytes.of(new byte[] {1}), Bytes.of(new byte[] {1})))
            .places(List.of(address("1 Main"), address("1 Main")))
            .build();

    assertEquals(Set.of("tags", "scores", "chips", "places"), paths(bad));
    assertEquals(
        Set.of("must only contain unique elements"),
        validator.validate(bad).stream()
            .map(ConstraintViolation::getMessage)
            .collect(Collectors.toSet()));
  }

  @Test
  void differentElementsAreUnique() {
    Uniques good =
        Uniques.builder()
            .tags(List.of("a", "A"))
            .scores(List.of(1, 2))
            .chips(List.of(Bytes.of(new byte[] {1}), Bytes.of(new byte[] {2})))
            .places(List.of(address("x"), address("y")))
            .build();

    assertTrue(validator.validate(good).isEmpty());
    assertTrue(validator.validate(Uniques.builder().build()).isEmpty());
  }

  @Test
  void nameSizeUpperBoundIsEnforced() {
    assertEquals(Set.of("name"), paths(validAccount().name("n".repeat(33)).build()));
  }

  @Test
  void tooManyTagsViolatesSize() {
    assertEquals(
        Set.of("tags"), paths(validAccount().tags(List.of("a", "b", "c", "d", "e", "f")).build()));
  }

  @Test
  void patternFlagMakesTheCodeCaseInsensitive() {
    assertTrue(validator.validate(validAccount().code("abc1").build()).isEmpty());
  }

  @Test
  void aMissingNotNullFieldIsRejectedWhenTheRecordIsBuilt() {
    // The constructor enforces not_null itself, so a record missing a required value never
    // exists for a validator to inspect: the builder reports both missing fields together.
    RecordViolationException e =
        assertThrows(
            RecordViolationException.class, () -> validAccount().address(null).born(null).build());

    List<String> paths = new ArrayList<>();
    for (ConstraintViolation<?> v : e.getConstraintViolations()) {
      paths.add(v.getPropertyPath().toString());
      assertEquals("{jakarta.validation.constraints.NotNull.message}", v.getMessageTemplate());
    }
    assertEquals(List.of("born", "address"), paths);
  }

  @Test
  void aRequiredMessageFieldHasNoDefault() {
    // The builder starts a not_null message field at null, so it must be set.
    assertThrows(
        RecordViolationException.class,
        () -> Account.builder().born(Instant.parse("2000-01-01T00:00:00Z")).build());
  }

  @Test
  void oneofMemberConstraintIsValidatedThroughTheCascadedOneofComponent() {
    // The oneof component carries @Valid, so Hibernate Validator cascades into whichever wrapper
    // record is set and reads the member's constraint from its value component.
    Account blank = validAccount().contact(new Account.Contact.PhoneValue("  ")).build();
    Account good = validAccount().contact(new Account.Contact.PhoneValue("555")).build();
    Account unconstrainedMember =
        validAccount().contact(new Account.Contact.HandleValue("")).build();

    assertEquals(Set.of("contact.value"), paths(blank));
    assertTrue(validator.validate(good).isEmpty());
    assertTrue(validator.validate(unconstrainedMember).isEmpty());
  }

  @Test
  void plainRecordIsAlwaysValid() {
    assertTrue(validator.validate(Plain.builder().name("").build()).isEmpty());
  }

  // --- helpers ---

  private static Account.Builder validAccount() {
    return Account.builder()
        .name("Ada")
        .email("ada@example.com")
        .code("ABC1")
        .age(36)
        .balance(10)
        .born(Instant.parse("1815-12-10T00:00:00Z"))
        .address(address("1 Main St"))
        .tags(List.of("a", "b"))
        .others(List.of(address("2 Main St")))
        .byKind(Map.of("home", address("3 Main St")));
  }

  private static Address address(String street) {
    return Address.builder().street(street).build();
  }

  private static <T> Set<String> paths(T record) {
    return paths(validator.validate(record));
  }

  private static <T> Set<String> paths(Set<ConstraintViolation<T>> violations) {
    Set<String> out = new TreeSet<>();
    for (ConstraintViolation<T> v : violations) {
      out.add(v.getPropertyPath().toString());
    }
    return out;
  }

  private static RecordComponent component(Class<? extends Record> type, String name) {
    for (RecordComponent c : type.getRecordComponents()) {
      if (c.getName().equals(name)) {
        return c;
      }
    }
    throw new AssertionError(type.getSimpleName() + " has no component " + name);
  }

  /** A Jakarta annotation on the component, read from its accessor (where records propagate it). */
  private static <A extends Annotation> A annotation(RecordComponent c, Class<A> type) {
    return c.getAccessor().getAnnotation(type);
  }

  private static List<Annotation> jakartaAnnotations(RecordComponent c) {
    return Arrays.stream(c.getAccessor().getAnnotations())
        .filter(a -> a.annotationType().getName().startsWith("jakarta.validation"))
        .toList();
  }
}
