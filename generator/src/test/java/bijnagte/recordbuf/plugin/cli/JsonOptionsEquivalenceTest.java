package bijnagte.recordbuf.plugin.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.ExtensionRegistry;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import recordbuf.RecordbufOptions;

/**
 * The options about JSON change no code of another format: without them, every fixture has the same
 * codec, {@code Interop} and Avro classes. So the golden cases of such an option need a golden in
 * Jackson JSON only.
 */
class JsonOptionsEquivalenceTest {

  /** The classes nested in a record that read and write another format than Jackson JSON. */
  private static final Pattern NESTED = Pattern.compile("\\bclass (\\w*Codec|Interop)\\b");

  @ParameterizedTest
  @ValueSource(
      strings = {"package_suffix=.rec", "package_suffix=.rec,avro_mode=native,proto_mode=both"})
  void theOtherFormatsAreTheSame(String parameter) throws IOException {
    ExtensionRegistry options = ExtensionRegistry.newInstance();
    RecordbufOptions.registerAllExtensions(options);
    CodeGeneratorRequest with =
        CodeGeneratorRequest.parseFrom(
            EditionsEquivalenceTest.request(parameter).toByteString(), options);
    CodeGeneratorRequest.Builder without = with.toBuilder();
    int[] cleared = {0};
    for (FileDescriptorProto.Builder file : without.getProtoFileBuilderList()) {
      file.getMessageTypeBuilderList().forEach(message -> clear(message, cleared));
    }
    assertTrue(cleared[0] > 20, "only " + cleared[0] + " options were cleared");

    Map<String, String> expected = otherFormats(EditionsEquivalenceTest.generate(with));
    Map<String, String> actual = otherFormats(EditionsEquivalenceTest.generate(without.build()));

    assertTrue(expected.size() > 200, () -> "only " + expected.size() + " classes were compared");
    assertEquals(expected.keySet(), actual.keySet());
    expected.forEach((name, code) -> assertEquals(code, actual.get(name), name));
  }

  private static void clear(DescriptorProto.Builder message, int[] cleared) {
    message.getNestedTypeBuilderList().forEach(nested -> clear(nested, cleared));
    message.getFieldBuilderList().stream()
        .filter(f -> f.getOptions().hasExtension(RecordbufOptions.jsonName))
        // Without another JSON name, such a field does not generate.
        .filter(f -> !f.getJsonName().equals("jsonExtras"))
        .forEach(f -> {
          f.getOptionsBuilder().clearExtension(RecordbufOptions.jsonName);
          cleared[0]++;
        });
    message.getFieldBuilderList().stream()
        .filter(f ->
            f.getOptions().getExtensionCount(RecordbufOptions.jsonAlias) > 0
                || f.getOptions().hasExtension(RecordbufOptions.jsonOmitDefault))
        .forEach(f -> {
          f.getOptionsBuilder()
              .clearExtension(RecordbufOptions.jsonAlias)
              .clearExtension(RecordbufOptions.jsonOmitDefault);
          cleared[0]++;
        });
    message.getOneofDeclBuilderList().stream()
        .filter(o ->
            o.getOptions().hasExtension(RecordbufOptions.jsonOneof)
                || o.getOptions().hasExtension(RecordbufOptions.jsonOneofStyle))
        .forEach(o -> {
          o.getOptionsBuilder()
              .clearExtension(RecordbufOptions.jsonOneof)
              .clearExtension(RecordbufOptions.jsonOneofStyle);
          cleared[0]++;
        });
  }

  /** The Avro files, and from every other file the classes of {@link #NESTED}. */
  private static Map<String, String> otherFormats(Map<String, String> files) {
    Map<String, String> out = new TreeMap<>();
    files.forEach((name, source) -> {
      if (name.contains("Avro")) {
        out.put(name, source);
        return;
      }
      Matcher nested = NESTED.matcher(source);
      while (nested.find()) {
        out.put(name + "#" + nested.group(1) + "@" + out.size(), block(source, nested.end()));
      }
    });
    return out;
  }

  /** The text from {@code start} to the end of the first block after it. */
  private static String block(String source, int start) {
    int depth = 0;
    for (int i = start; i < source.length(); i++) {
      char c = source.charAt(i);
      if (c == '{') {
        depth++;
      } else if (c == '}' && --depth == 0) {
        return source.substring(start, i + 1);
      }
    }
    throw new IllegalArgumentException("no block after " + start);
  }
}
