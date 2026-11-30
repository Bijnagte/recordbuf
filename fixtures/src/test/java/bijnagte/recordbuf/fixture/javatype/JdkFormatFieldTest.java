package bijnagte.recordbuf.fixture.javatype;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import bijnagte.recordbuf.fixture.javatype.rec.JdkPatternField;
import bijnagte.recordbuf.fixture.javatype.rec.JdkPatternField.JdkPatternFieldCodec;
import bijnagte.recordbuf.fixture.javatype.rec.JdkTemporalFields;
import bijnagte.recordbuf.fixture.javatype.rec.JdkTemporalFields.JdkTemporalFieldsCodec;
import bijnagte.recordbuf.fixture.javatype.rec.JdkValueFields;
import bijnagte.recordbuf.fixture.javatype.rec.JdkValueFields.JdkValueFieldsCodec;
import bijnagte.recordbuf.json.RecordbufJsonModule;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.google.protobuf.CodedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import tools.jackson.databind.json.JsonMapper;

/**
 * The built-in JDK formats through the generated surfaces (goldens live in {@link FormatCases}): a
 * string the format cannot parse names its field instead of defaulting, and {@link Pattern}, which
 * has identity equality and so cannot ride the golden matrix, round-trips structurally.
 */
class JdkFormatFieldTest {

  @Test
  void anUnparseableValueNamesItsFieldForEveryFormatFamily() throws IOException {
    // numbers
    assertEquals(List.of("amount"), paths(() -> JdkValueFieldsCodec.decode(string(1, "1,5"))));
    assertEquals(List.of("serial"), paths(() -> JdkValueFieldsCodec.decode(string(2, "+5"))));
    // locale: never the root locale
    assertEquals(List.of("language"), paths(() -> JdkValueFieldsCodec.decode(string(3, "nl_NL"))));
    // zones: never GMT
    assertEquals(List.of("zone"), paths(() -> JdkValueFieldsCodec.decode(string(6, "Mars/Base"))));
    // enums, case-sensitive
    assertEquals(List.of("weekday"), paths(() -> JdkValueFieldsCodec.decode(string(9, "monday"))));
    assertEquals(
        List.of("months[0]"), paths(() -> JdkValueFieldsCodec.decode(string(13, "SMARCH"))));
    // oneof enum member
    assertEquals(
        List.of("anchorDay"), paths(() -> JdkValueFieldsCodec.decode(string(11, "FUNDAY"))));
    // temporal
    assertEquals(
        List.of("date"), paths(() -> JdkTemporalFieldsCodec.decode(string(1, "2020-02-30"))));
    assertEquals(List.of("time"), paths(() -> JdkTemporalFieldsCodec.decode(string(2, ""))));
  }

  @Test
  void aKnownOneofEnumMemberUnwrapsToItsNamedType() throws IOException {
    JdkValueFields decoded = JdkValueFieldsCodec.decode(string(11, "FRIDAY"));
    if (!(decoded.anchor() instanceof JdkValueFields.Anchor.AnchorDayValue day)) {
      throw new AssertionError("the oneof member was lost: " + decoded.anchor());
    }
    assertEquals(DayOfWeek.FRIDAY, day.value());
  }

  @Test
  void localTimeIsSentWithSecondsAndAcceptsTheShortFormOnTheWire() throws IOException {
    JdkTemporalFields decoded = JdkTemporalFieldsCodec.decode(string(2, "10:15"));
    assertEquals(LocalTime.of(10, 15), decoded.time());
  }

  @Test
  void patternRoundTripsItsExpressionAndDropsFlags() throws IOException {
    JdkPatternField field =
        JdkPatternField.builder()
            .expression(Pattern.compile("^a+$", Pattern.CASE_INSENSITIVE))
            .build();
    JdkPatternField back = JdkPatternFieldCodec.decode(JdkPatternFieldCodec.encode(field));
    assertEquals("^a+$", back.expression().pattern());
    assertEquals(0, back.expression().flags());

    JsonMapper mapper = JsonMapper.builder().addModule(new RecordbufJsonModule()).build();
    String json = mapper.writeValueAsString(field);
    assertEquals("{\"expression\":\"^a+$\"}", json);
    assertEquals("^a+$", mapper.readValue(json, JdkPatternField.class).expression().pattern());
  }

  @Test
  void anInvalidPatternNamesItsField() throws IOException {
    assertEquals(List.of("expression"), paths(() -> JdkPatternFieldCodec.decode(string(1, "("))));
  }

  private static List<String> paths(Executable decode) {
    RecordViolationException e = assertThrows(RecordViolationException.class, decode);
    return e.getConstraintViolations().stream().map(v -> v.getPropertyPath().toString()).toList();
  }

  private static byte[] string(int number, String value) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CodedOutputStream stream = CodedOutputStream.newInstance(out);
    stream.writeString(number, value);
    stream.flush();
    return out.toByteArray();
  }
}
