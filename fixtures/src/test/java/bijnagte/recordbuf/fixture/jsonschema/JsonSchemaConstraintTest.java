package bijnagte.recordbuf.fixture.jsonschema;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.fixture.validation.rec.Account;
import bijnagte.recordbuf.fixture.validation.rec.Elements;
import bijnagte.recordbuf.fixture.validation.rec.Ledger;
import bijnagte.recordbuf.fixture.validation.rec.Plain;
import bijnagte.recordbuf.fixture.validation.rec.Uniques;
import com.networknt.schema.Schema;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The constraints of the {@code validation.proto} fixture as the generated input definitions enforce them:
 * each emitted constraint rejects a violating payload and accepts its boundary (R13), the ones with
 * no JSON Schema equivalent let their payloads through (R10), unknown properties are fine (R7), and
 * a presence field accepts {@code null} where a plain scalar does not (KTD8).
 */
class JsonSchemaConstraintTest {

  private static final Schema ACCOUNT = input(Account.class);
  private static final Schema ELEMENTS = input(Elements.class);
  private static final Schema LEDGER = input(Ledger.class);
  private static final Schema PLAIN = input(Plain.class);

  private static final Schema UNIQUES = input(Uniques.class);

  private static Schema input(Class<?> recordType) {
    return JsonSchemaRegistry.instance().inputOf(recordType).orElseThrow();
  }

  private static final String VALID =
      """
      {"name":"Ada","email":"ada@example.com","code":"ABC1","age":36,"balance":5,
       "born":"1815-12-10T00:00:00Z","address":{"street":"1 Main"},"tags":["a"]}
      """;

  /** The valid account with one member replaced (or added), as a JSON object text. */
  private static String with(String member, String value) {
    String base = VALID.strip();
    String quoted = "\"" + member + "\":";
    int at = base.indexOf(quoted);
    if (at < 0) {
      return base.substring(0, base.length() - 1) + "," + quoted + value + "}";
    }
    int end = at + quoted.length();
    int depth = 0;
    int i = end;
    for (; i < base.length(); i++) {
      char c = base.charAt(i);
      if (c == '{' || c == '[') {
        depth++;
      }
      if (c == '}' || c == ']') {
        if (depth == 0) {
          break;
        }
        depth--;
      }
      if (c == ',' && depth == 0) {
        break;
      }
    }
    return base.substring(0, end) + value + base.substring(i);
  }

  private static void accepts(Schema schema, String json) {
    List<String> errors = JsonSchemaRegistry.errors(schema, json);
    assertTrue(errors.isEmpty(), errors + "\n" + json);
  }

  private static void rejects(Schema schema, String json, String... atLocation) {
    List<String> errors = JsonSchemaRegistry.errors(schema, json);
    assertFalse(errors.isEmpty(), "expected a violation for " + json);
    for (String location : atLocation) {
      assertTrue(
          errors.stream().anyMatch(e -> e.startsWith(location)),
          "expected an error at " + location + " in " + errors);
    }
  }

  @Test
  void uniqueItemsRejectsEqualElements() {
    accepts(UNIQUES, "{\"tags\":[\"a\",\"b\"],\"places\":[{\"street\":\"x\"},{\"street\":\"y\"}]}");
    rejects(UNIQUES, "{\"tags\":[\"a\",\"a\"]}", "/tags");
    rejects(UNIQUES, "{\"places\":[{\"street\":\"x\"},{\"street\":\"x\"}]}", "/places");
  }

  @Test
  void elementConstraintsApplyToItemsKeysAndValues() {
    accepts(ELEMENTS, "{\"emails\":[\"ada@example.com\"],\"scores\":[0,100],\"stock\":{\"a\":1}}");
    rejects(ELEMENTS, "{\"emails\":[\"ada@example.com\",\"nope\"]}", "/emails/1");
    rejects(ELEMENTS, "{\"scores\":[101]}", "/scores/0");
    rejects(ELEMENTS, "{\"stock\":{\"a\":0}}", "/stock/a");
    rejects(ELEMENTS, "{\"places\":{\"x\":{\"street\":\"s\"}}}", "/places");
  }

  @Test
  void theBaselineAccountIsValid() {
    accepts(ACCOUNT, VALID);
  }

  @Test
  void sizeAndNotBlankOnAString() {
    rejects(ACCOUNT, with("name", "\"\""), "/name");
    rejects(ACCOUNT, with("name", "\"   \""), "/name");
    rejects(ACCOUNT, with("name", "\"" + "x".repeat(33) + "\""), "/name");
    accepts(ACCOUNT, with("name", "\"" + "x".repeat(32) + "\""));
    accepts(ACCOUNT, with("name", "\"x\""));
  }

  @Test
  void emailIsAFormat() {
    rejects(ACCOUNT, with("email", "\"not-an-address\""), "/email");
    accepts(ACCOUNT, with("email", "\"a@b.co\""));
  }

  @Test
  void minAndMaxOnAnInteger() {
    rejects(ACCOUNT, with("age", "-1"), "/age");
    rejects(ACCOUNT, with("age", "151"), "/age");
    accepts(ACCOUNT, with("age", "0"));
    accepts(ACCOUNT, with("age", "150"));
  }

  @Test
  void anInt32FieldKeepsItsTypeRange() {
    rejects(PLAIN, "{\"name\":1}", "/name");
    rejects(ACCOUNT, with("age", "4294967296"), "/age");
  }

  @Test
  void positiveIsExclusiveOfZero() {
    rejects(ACCOUNT, with("balance", "0"), "/balance");
    rejects(ACCOUNT, with("balance", "-3"), "/balance");
    accepts(ACCOUNT, with("balance", "1"));
  }

  @Test
  void notEmptyAndSizeOnAList() {
    rejects(ACCOUNT, with("tags", "[]"), "/tags");
    rejects(ACCOUNT, with("tags", "[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]"), "/tags");
    accepts(ACCOUNT, with("tags", "[\"a\",\"b\",\"c\",\"d\",\"e\"]"));
  }

  @Test
  void notNullMakesAFieldRequiredAndNonNull() {
    rejects(ACCOUNT, VALID.strip().replace(",\"address\":{\"street\":\"1 Main\"}", ""), ": ");
    rejects(ACCOUNT, with("address", "null"), "/address");
    rejects(ACCOUNT, with("born", "null"), "/born");
  }

  @Test
  void aNestedMessageCarriesItsOwnConstraints() {
    rejects(ACCOUNT, with("address", "{\"street\":\"\"}"), "/address/street");
    rejects(ACCOUNT, with("others", "[{\"street\":\"\"}]"), "/others/0/street");
    accepts(ACCOUNT, with("others", "[{\"street\":\"2 Side\"}]"));
  }

  @Test
  void constraintsWithoutAnEquivalentLetTheirPayloadsThrough() {
    // past: a future birth date. pattern with flags: a lower-case code the flagless form rejects.
    accepts(ACCOUNT, with("born", "\"2999-01-01T00:00:00Z\""));
    accepts(ACCOUNT, with("code", "\"abc1\""));
    accepts(ACCOUNT, with("code", "\"zzzzzz\""));
  }

  @Test
  void unknownPropertiesAreAccepted() {
    accepts(ACCOUNT, with("somethingNew", "{\"nested\":[1,2]}"));
    accepts(PLAIN, "{\"name\":\"x\",\"extra\":true}");
  }

  @Test
  void aPresenceFieldAcceptsNullAndAPlainScalarDoesNot() {
    accepts(LEDGER, "{\"ref\":null,\"at\":\"2024-01-01T00:00:00Z\"}");
    accepts(LEDGER, "{\"owner\":null,\"at\":\"2024-01-01T00:00:00Z\"}");
    rejects(PLAIN, "{\"name\":null}", "/name");
    rejects(LEDGER, "{\"at\":null}", "/at");
  }

  @Test
  void aOneofNamesItsMemberAndHoldsAtMostOne() {
    accepts(ACCOUNT, with("contact", "\"phone\"").replace("}", ",\"phone\":\"555\"}"));
    accepts(ACCOUNT, with("handle", "\"ada\""));
    rejects(ACCOUNT, with("phone", "\"555\"").replace("}", ",\"handle\":\"ada\"}"), ": ");
    rejects(ACCOUNT, with("contact", "\"phone\""), ": ");
    rejects(ACCOUNT, with("contact", "\"neither\""), "/contact");
    rejects(ACCOUNT, with("phone", "\"  \""), "/phone");
  }
}
