package bijnagte.recordbuf.plugin;

import bijnagte.recordbuf.codegen.source.Formatter;
import bijnagte.recordbuf.plugin.bridge.PluginParameters;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Turns a {@link CodeGeneratorRequest} into a {@link CodeGeneratorResponse}: one Java source file
 * per top-level type of each file in {@code file_to_generate}, plus each enabled format bridge's
 * output. The other {@code proto_file} entries are dependencies: they are not generated, but feed
 * the type-resolution table. Holds no per-request state; each call runs in its own {@link
 * GenerationRun}.
 */
public final class CodeGenerator {

  /** recordbuf's options file: compiled alongside user protos, never generated from. */
  static final String OPTIONS_FILE = "recordbuf_options.proto";

  private final Formatter formatter;

  /** A generator whose output is formatted with google-java-format, as the protoc plugin's is. */
  public CodeGenerator() {
    this(GoogleJavaFormatter.getInstance());
  }

  /**
   * A generator with a chosen formatter. {@code verify} passes {@link Formatter#IDENTITY}: it runs
   * every validation and renders every file but skips the formatting pass.
   */
  public CodeGenerator(Formatter formatter) {
    this.formatter = formatter;
  }

  /** Run generation; returns a response ready to serialize to the client. */
  public CodeGeneratorResponse generate(CodeGeneratorRequest request) {
    PluginParameters params = PluginParameters.parse(request.getParameter());
    requireKnownParameters(params);
    return new GenerationRun(request, params, formatter).generate();
  }

  /**
   * Rejects a request that names a parameter the plugin does not read, so a misspelled key fails
   * the run instead of silently doing nothing.
   *
   * @throws IllegalStateException naming the unknown keys and the known ones
   */
  private static void requireKnownParameters(PluginParameters params) {
    Set<String> unknown = params.unknownKeys();
    if (unknown.isEmpty()) {
      return;
    }
    for (String key : unknown) {
      String replacement =
          switch (key) {
            case "avro_native", "avroNative" -> PluginParameters.AVRO_MODE;
            case "protobufJava", "protobuf_java" -> PluginParameters.PROTO_MODE;
            default -> null;
          };
      if (replacement != null) {
        throw new IllegalStateException(
            "plugin parameter \"" + key + "\" was removed; use \"" + replacement + "\" instead");
      }
    }
    throw new IllegalStateException(
        "unknown plugin parameter "
            + unknown.stream().map(key -> "\"" + key + "\"").collect(Collectors.joining(", "))
            + "; known parameters are "
            + PluginParameters.KNOWN_KEYS);
  }
}
