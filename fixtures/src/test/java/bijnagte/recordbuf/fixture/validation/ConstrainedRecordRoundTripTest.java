package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import bijnagte.recordbuf.fixture.golden.format.AvroBinaryFormat;
import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Address;
import bijnagte.recordbuf.fixture.validation.rec.Elements;
import bijnagte.recordbuf.fixture.validation.rec.Ledger;
import bijnagte.recordbuf.fixture.validation.rec.Plain;
import bijnagte.recordbuf.fixture.validation.rec.Stamp;
import bijnagte.recordbuf.fixture.validation.rec.Uniques;
import bijnagte.recordbuf.runtime.ProtobufMessage;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Constraint annotations change no serialization: a record of {@code validation.proto} still
 * round-trips through the wire format, Jackson and Avro, whichever oneof member is set.
 */
class ConstrainedRecordRoundTripTest {

  private static final JsonMapper MAPPER = new JsonMapper();

  private static Account account(Account.Contact contact) {
    return Account.builder()
        .name("Ada")
        .email("ada@example.com")
        .code("ABC1")
        .age(36)
        .balance(10)
        .born(Instant.parse("1815-12-10T00:00:00Z"))
        .address(Address.builder().street("1 Main St").build())
        .tags(List.of("a", "b"))
        .others(List.of(Address.builder().street("2 Main St").build()))
        .byKind(Map.of("home", Address.builder().street("3 Main St").build()))
        .contact(contact)
        .build();
  }

  /** Why {@code unique_items} does not take two such messages for duplicates. */
  @Test
  void anUnknownFieldMakesAMessageDifferent() throws Exception {
    // Street "x", then field 9, which Address does not have.
    Address unknown = Address.fromBytes(new byte[] {10, 1, 'x', 72, 1});

    assertEquals("x", unknown.street());
    assertNotEquals(Address.builder().street("x").build(), unknown);
  }

  private static List<Account> accounts() {
    return List.of(
        account(new Account.Contact.PhoneValue("555")),
        account(new Account.Contact.HandleValue("@ada")),
        account(null));
  }

  /** Constrained elements, and a map whose decoder holds a value's violations until its key. */
  private static List<Record> containers() {
    Stamp stamp =
        Stamp.builder()
            .at(Instant.parse("2020-01-01T00:00:00Z"))
            .ref(UUID.fromString("9b2f3c1e-4d5a-7f60-8e9b-1c2d3e4f5a6b"))
            .build();
    return List.of(
        Elements.builder().build(),
        // Only a Validator checks unique_items: the duplicates stay, in their order.
        Uniques.builder().tags(List.of("a", "b", "a")).scores(List.of(1, 1)).build(),
        Elements.builder()
            .emails(List.of("ada@example.com", "bob@example.com"))
            .scores(List.of(0, 100))
            .visits(List.of(Instant.parse("2020-01-01T00:00:00Z")))
            .stock(Map.of("apples", 3L))
            .places(Map.of("home", Address.builder().street("3 Main St").build()))
            .build(),
        Ledger.builder()
            .owner(stamp)
            .history(List.of(stamp))
            .byId(Map.of("k", stamp))
            .pick(new Ledger.Pick.LabelValue("l"))
            .at(stamp.at())
            .build());
  }

  @Test
  void constrainedContainersRoundTrip() throws Exception {
    AvroBinaryFormat avro = new AvroBinaryFormat();
    for (Record record : containers()) {
      byte[] wire = ((ProtobufMessage) record).toByteArray();
      assertEquals(
          record,
          switch (record) {
            case Elements _ -> Elements.fromBytes(wire);
            case Uniques _ -> Uniques.fromBytes(wire);
            default -> Ledger.fromBytes(wire);
          });
      assertEquals(
          record, MAPPER.readValue(MAPPER.writeValueAsString(record), record.getClass()));
      assertEquals(record, avro.deserialize(avro.serialize(record), record.getClass()));
    }
  }

  @Test
  void wireRoundTrips() throws IOException {
    for (Account account : accounts()) {
      assertEquals(account, Account.fromBytes(account.toByteArray()));
    }
    Plain plain = Plain.builder().name("p").build();
    assertEquals(plain, Plain.fromBytes(plain.toByteArray()));
  }

  @Test
  void jacksonRoundTrips() {
    for (Account account : accounts()) {
      String json = MAPPER.writeValueAsString(account);
      assertEquals(account, MAPPER.readValue(json, Account.class));
    }
  }

  @Test
  void avroRoundTrips() throws Exception {
    // The binary golden format encodes through the Avro wrapper and sets up Avro's class trust.
    AvroBinaryFormat avro = new AvroBinaryFormat();
    for (Account account : accounts()) {
      assertEquals(account, avro.deserialize(avro.serialize(account), Account.class));
    }
  }
}
