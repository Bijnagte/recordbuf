package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import bijnagte.recordbuf.fixture.golden.format.AvroBinaryFormat;
import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Address;
import bijnagte.recordbuf.fixture.validation.rec.Plain;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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

  private static List<Account> accounts() {
    return List.of(
        account(new Account.Contact.PhoneValue("555")),
        account(new Account.Contact.HandleValue("@ada")),
        account(null));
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
