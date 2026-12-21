package bijnagte.recordbuf.plugin.avro;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.plugin.CodeGenerator;
import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.DynamicMessage;
import com.google.protobuf.TextFormat;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorRequest;
import com.google.protobuf.compiler.PluginProtos.CodeGeneratorResponse;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import javax.tools.Diagnostic.Kind;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;

/**
 * Generates the Avro output of proto text in one mode, compiles it with a driver per root message
 * in-process, and runs the driver in a class loader of its own that holds Avro, the runtimes and
 * the generated classes, so {@code SpecificData.get()} finds the generated classes by name as it
 * does in an application. The wrapper and the native output of the same proto are generated and run
 * separately, and the tests compare what the drivers return.
 */
final class WrapperHarness {

  /** The package the generated sources name for the proto packages' records. */
  static final String RECORD_SUFFIX = "rec";

  /** The driver's package. */
  private static final String DRIVER_PACKAGE = "wrapdrv";

  private WrapperHarness() {}

  /**
   * The Avro operations of one root message, as the application code would call them; the same
   * driver source compiles against the wrapper output and the native output.
   */
  private static final String DRIVER =
      """
      package wrapdrv;

      import java.io.ByteArrayOutputStream;
      import java.nio.ByteBuffer;
      import java.util.Arrays;
      import org.apache.avro.Schema;
      import org.apache.avro.io.BinaryDecoder;
      import org.apache.avro.io.BinaryEncoder;
      import org.apache.avro.io.DecoderFactory;
      import org.apache.avro.io.Decoder;
      import org.apache.avro.io.EncoderFactory;
      import org.apache.avro.io.Encoder;
      import org.apache.avro.io.JsonEncoder;
      import org.apache.avro.specific.SpecificData;
      import org.apache.avro.specific.SpecificDatumReader;
      import org.apache.avro.specific.SpecificDatumWriter;
      import %AVRO_PKG%.%ROOT%Avro;
      import %REC_PKG%.%ROOT%;

      public final class Drv%ROOT% {

        private static final Schema SCHEMA = %ROOT%Avro.getClassSchema();

        private static %ROOT% record(byte[] proto) throws Exception {
          return %ROOT%.%ROOT%Codec.decode(proto);
        }

        private static %ROOT%Avro toAvro(%ROOT% record) {
          return %TO_AVRO%;
        }

        private static %ROOT% fromAvro(%ROOT%Avro avro) {
          return %FROM_AVRO%;
        }

        private static byte[] binary(byte[] proto, SpecificData model) throws Exception {
          ByteArrayOutputStream bytes = new ByteArrayOutputStream();
          BinaryEncoder out = EncoderFactory.get().binaryEncoder(bytes, null);
          SpecificDatumWriter<%ROOT%Avro> writer =
              model == null ? new SpecificDatumWriter<>(SCHEMA) : new SpecificDatumWriter<>(SCHEMA, model);
          writer.write(toAvro(record(proto)), out);
          out.flush();
          return bytes.toByteArray();
        }

        private static byte[] json(byte[] proto, SpecificData model) throws Exception {
          ByteArrayOutputStream bytes = new ByteArrayOutputStream();
          JsonEncoder out = EncoderFactory.get().jsonEncoder(SCHEMA, bytes);
          SpecificDatumWriter<%ROOT%Avro> writer =
              model == null ? new SpecificDatumWriter<>(SCHEMA) : new SpecificDatumWriter<>(SCHEMA, model);
          writer.write(toAvro(record(proto)), out);
          out.flush();
          return bytes.toByteArray();
        }

        private static SpecificDatumReader<%ROOT%Avro> reader(SpecificData model) {
          return model == null
              ? new SpecificDatumReader<>(SCHEMA)
              : new SpecificDatumReader<>(SCHEMA, SCHEMA, model);
        }

        private static boolean decodes(byte[] avro, byte[] proto, SpecificData model) throws Exception {
          BinaryDecoder in = DecoderFactory.get().binaryDecoder(avro, null);
          %ROOT%Avro read = reader(model).read(null, in);
          return fromAvro(read).equals(record(proto));
        }

        private static boolean decodesJson(byte[] json, byte[] proto, SpecificData model) throws Exception {
          Decoder in = DecoderFactory.get().jsonDecoder(SCHEMA, new String(json, "UTF-8"));
          %ROOT%Avro read = reader(model).read(null, in);
          return fromAvro(read).equals(record(proto));
        }

        private static boolean decodesReused(
            byte[] first, byte[] second, byte[] proto, SpecificData model) throws Exception {
          SpecificDatumReader<%ROOT%Avro> reader = reader(model);
          %ROOT%Avro reused = reader.read(null, DecoderFactory.get().binaryDecoder(first, null));
          %ROOT%Avro again = reader.read(reused, DecoderFactory.get().binaryDecoder(second, null));
          return again == reused && fromAvro(again).equals(record(proto));
        }

        public static String schema() {
          return SCHEMA.toString();
        }

        public static byte[] binary(byte[] proto) throws Exception {
          return binary(proto, null);
        }

        public static byte[] binaryIndexed(byte[] proto) throws Exception {
          return binary(proto, SpecificData.get());
        }

        public static byte[] json(byte[] proto) throws Exception {
          return json(proto, null);
        }

        public static byte[] jsonIndexed(byte[] proto) throws Exception {
          return json(proto, SpecificData.get());
        }

        public static byte[] single(byte[] proto) throws Exception {
          ByteBuffer buffer = toAvro(record(proto)).toByteBuffer();
          byte[] bytes = new byte[buffer.remaining()];
          buffer.get(bytes);
          return bytes;
        }

        public static boolean decodes(byte[] avro, byte[] proto) throws Exception {
          return decodes(avro, proto, null);
        }

        public static boolean decodesIndexed(byte[] avro, byte[] proto) throws Exception {
          return decodes(avro, proto, SpecificData.get());
        }

        public static boolean decodesJson(byte[] json, byte[] proto) throws Exception {
          return decodesJson(json, proto, null);
        }

        public static boolean decodesJsonIndexed(byte[] json, byte[] proto) throws Exception {
          return decodesJson(json, proto, SpecificData.get());
        }

        public static boolean decodesSingle(byte[] single, byte[] proto) throws Exception {
          return fromAvro(%ROOT%Avro.fromByteBuffer(ByteBuffer.wrap(single))).equals(record(proto));
        }

        public static boolean decodesReused(byte[] first, byte[] second, byte[] proto) throws Exception {
          return decodesReused(first, second, proto, null);
        }

        public static boolean decodesReusedIndexed(byte[] first, byte[] second, byte[] proto)
            throws Exception {
          return decodesReused(first, second, proto, SpecificData.get());
        }

        private static boolean decodesResolved(
            byte[] writerSchema, byte[] avro, byte[] proto, SpecificData model) throws Exception {
          Schema writer = new Schema.Parser().parse(new String(writerSchema, "UTF-8"));
          SpecificDatumReader<%ROOT%Avro> reader =
              model == null
                  ? new SpecificDatumReader<>(writer, SCHEMA)
                  : new SpecificDatumReader<>(writer, SCHEMA, model);
          BinaryDecoder in = DecoderFactory.get().binaryDecoder(avro, null);
          return fromAvro(reader.read(null, in)).equals(record(proto));
        }

        public static boolean decodesResolved(byte[] writerSchema, byte[] avro, byte[] proto)
            throws Exception {
          return decodesResolved(writerSchema, avro, proto, null);
        }

        public static boolean decodesResolvedIndexed(byte[] writerSchema, byte[] avro, byte[] proto)
            throws Exception {
          return decodesResolved(writerSchema, avro, proto, SpecificData.get());
        }

        public static String decodedString(byte[] avro, byte[] proto, boolean indexed) throws Exception {
          BinaryDecoder in = DecoderFactory.get().binaryDecoder(avro, null);
          return fromAvro(reader(indexed ? SpecificData.get() : null).read(null, in))
              .toString()
              .replaceAll("@[0-9a-f]+", "");
        }

        public static String originalString(byte[] proto) throws Exception {
          return record(proto).toString().replaceAll("@[0-9a-f]+", "");
        }

        public static byte[] viaProtobuf(byte[] avro) throws Exception {
          BinaryDecoder in = DecoderFactory.get().binaryDecoder(avro, null);
          return %ROOT%.%ROOT%Codec.encode(fromAvro(reader(null).read(null, in)));
        }
      }
      """;

  /** One generated, compiled and loaded output of some proto text. */
  static final class Run implements AutoCloseable {

    private final Map<String, String> sources;
    private final URLClassLoader loader;
    private final Path classes;

    private Run(Map<String, String> sources, URLClassLoader loader, Path classes) {
      this.sources = sources;
      this.loader = loader;
      this.classes = classes;
    }

    /** The generated files by response name, drivers excluded. */
    Map<String, String> sources() {
      return sources;
    }

    /** The loader that holds the generated classes and their Avro libraries. */
    ClassLoader loader() {
      return loader;
    }

    /** The directory the classes were compiled into. */
    Path classes() {
      return classes;
    }

    /** Calls a static driver method of {@code root} and returns its result. */
    Object call(String root, String method, Object... args) {
      Thread thread = Thread.currentThread();
      ClassLoader previous = thread.getContextClassLoader();
      // Service loaders (the format registry) look through the context loader, as in an
      // application.
      thread.setContextClassLoader(loader);
      try {
        Class<?>[] types =
            Arrays.stream(args)
                .map(a ->
                    a instanceof byte[]
                        ? byte[].class
                        : a instanceof Boolean ? boolean.class : a.getClass())
                .toArray(Class<?>[]::new);
        return loader
            .loadClass(DRIVER_PACKAGE + ".Drv" + root)
            .getMethod(method, types)
            .invoke(null, args);
      } catch (InvocationTargetException e) {
        if (e.getCause() instanceof RuntimeException runtime) {
          throw runtime;
        }
        if (e.getCause() instanceof Error error) {
          throw error;
        }
        throw new IllegalStateException(e.getCause());
      } catch (ReflectiveOperationException e) {
        throw new IllegalStateException(e);
      } finally {
        thread.setContextClassLoader(previous);
      }
    }

    /** The bytes a driver method returns. */
    byte[] bytes(String root, String method, Object... args) {
      return (byte[]) call(root, method, args);
    }

    /** The boolean a driver method returns. */
    boolean flag(String root, String method, Object... args) {
      return (Boolean) call(root, method, args);
    }

    @Override
    public void close() throws IOException {
      loader.close();
    }
  }

  /**
   * Generates {@code files} in a mode, compiles the output with a driver per root, and loads it.
   *
   * @param nativeAvro whether {@code avro_mode} is native
   * @param logicalTypes whether {@code avro_logical_types} is on
   * @param roots the root message names the drivers drive (their files must declare them)
   * @param files the parsed files, dependencies before dependents
   */
  static Run run(
      boolean nativeAvro, boolean logicalTypes, List<String> roots, ProtoText.Parsed... files)
      throws Exception {
    return run(nativeAvro, logicalTypes, roots, Map.of(), files);
  }

  /**
   * As {@link #run(boolean, boolean, List, ProtoText.Parsed...)}, with a {@code driverPackages}
   * override mapping a root to the proto package of its wrapper.
   */
  static Run run(
      boolean nativeAvro,
      boolean logicalTypes,
      List<String> roots,
      Map<String, String> rootPackages,
      ProtoText.Parsed... files)
      throws Exception {
    Map<String, String> sources = generate(nativeAvro, logicalTypes, files);
    List<JavaFileObject> units = new ArrayList<>();
    sources.forEach((name, content) -> {
      if (name.endsWith(".java")) {
        units.add(source(name, content));
      }
    });
    for (String root : roots) {
      String pkg =
          rootPackages.containsKey(root)
              ? rootPackages.get(root)
              : files[files.length - 1].descriptor().getPackage();
      String driver =
          DRIVER
              .replace("%AVRO_PKG%", pkg)
              .replace("%REC_PKG%", pkg + "." + RECORD_SUFFIX)
              .replace("%ROOT%", root)
              .replace(
                  "%TO_AVRO%",
                  nativeAvro
                      ? pkg + "." + RECORD_SUFFIX + "." + root + "AvroConverter.fromRecord(record)"
                      : root + "Avro.of(record)")
              .replace(
                  "%FROM_AVRO%",
                  nativeAvro
                      ? pkg + "." + RECORD_SUFFIX + "." + root + "AvroConverter.toRecord(avro)"
                      : "avro.record()");
      units.add(source(DRIVER_PACKAGE + "/Drv" + root + ".java", driver));
    }
    Path classes = compile(units);
    return new Run(sources, loader(classes), classes);
  }

  /** The files the generator returns for {@code files}, by name; fails when it reports an error. */
  static Map<String, String> generate(
      boolean nativeAvro, boolean logicalTypes, ProtoText.Parsed... files) {
    return generate(nativeAvro, logicalTypes, "", files);
  }

  /** As above, with {@code extraParameters} (comma-separated {@code key=value}s) appended. */
  static Map<String, String> generate(
      boolean nativeAvro, boolean logicalTypes, String extraParameters, ProtoText.Parsed... files) {
    CodeGeneratorRequest.Builder request =
        CodeGeneratorRequest.newBuilder()
            .setParameter(
                "package_suffix="
                    + RECORD_SUFFIX
                    + ",avro_mode="
                    + (nativeAvro ? "native" : "direct")
                    + ",avro_logical_types="
                    + (logicalTypes ? "on" : "off")
                    + (extraParameters.isEmpty() ? "" : "," + extraParameters));
    List<String> added = new ArrayList<>();
    for (ProtoText.Parsed file : files) {
      file.closure()
          .forEach(descriptor -> {
            if (!added.contains(descriptor.getName())) {
              added.add(descriptor.getName());
              request.addProtoFile(descriptor.toProto());
            }
          });
      request.addFileToGenerate(file.descriptor().getName());
    }
    CodeGeneratorResponse response = new CodeGenerator().generate(request.build());
    assertFalse(response.hasError(), response.getError());
    Map<String, String> out = new TreeMap<>();
    response.getFileList().forEach(f -> out.put(f.getName(), f.getContent()));
    return out;
  }

  @SuppressWarnings("StringSplitter") // the class path has no empty entries
  private static Path compile(List<JavaFileObject> units) throws IOException {
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    assertNotNull(compiler, "a JDK (not a JRE) is required for this test");
    var diagnostics = new DiagnosticCollector<JavaFileObject>();
    try (var fileManager = compiler.getStandardFileManager(diagnostics, null, null)) {
      fileManager.setLocation(
          StandardLocation.CLASS_PATH,
          Arrays.stream(System.getProperty("java.class.path").split(File.pathSeparator))
              .map(File::new)
              .toList());
      Path classes = Files.createTempDirectory("recordbuf-avro-wrapper");
      boolean ok =
          compiler
              .getTask(
                  null,
                  fileManager,
                  diagnostics,
                  List.of(
                      "-d",
                      classes.toString(),
                      "-proc:none",
                      "-Xlint:all,-serial,-processing,-deprecation"),
                  null,
                  units)
              .call();
      assertTrue(ok, "the generated sources must compile:\n" + diagnostics.getDiagnostics());
      assertTrue(
          diagnostics.getDiagnostics().stream()
              .filter(d -> d.getSource() != null && !d.getSource().getName().contains("Drv"))
              .noneMatch(d -> d.getKind() == Kind.WARNING),
          "the generated sources must compile without warnings:\n" + diagnostics.getDiagnostics());
      return classes;
    }
  }

  /** A loader over the test classpath and {@code classes}, sharing nothing with the test's own. */
  @SuppressWarnings("StringSplitter") // the class path has no empty entries
  private static URLClassLoader loader(Path classes) throws IOException {
    List<URL> urls = new ArrayList<>();
    urls.add(classes.toUri().toURL());
    for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
      urls.add(new File(entry).toURI().toURL());
    }
    return new URLClassLoader(urls.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
  }

  private static JavaFileObject source(String name, String content) {
    return new SimpleJavaFileObject(URI.create("string:///" + name), JavaFileObject.Kind.SOURCE) {
      @Override
      public CharSequence getCharContent(boolean ignoreEncodingErrors) {
        return content;
      }
    };
  }

  // ---- sample data ----

  /**
   * The protobuf bytes of {@code message} of {@code file}, built from proto text format. The record
   * codecs decode them, so both modes start from the same record.
   */
  static byte[] proto(ProtoText.Parsed file, String message, String textFormat) {
    Descriptor descriptor = file.descriptor().findMessageTypeByName(message);
    DynamicMessage.Builder builder = DynamicMessage.newBuilder(descriptor);
    try {
      TextFormat.merge(textFormat, builder);
    } catch (TextFormat.ParseException e) {
      throw new IllegalArgumentException(e);
    }
    return builder.build().toByteArray();
  }

  /** {@code proto} with one varint field appended that the message does not declare. */
  static byte[] withUnknownVarint(byte[] proto, int number, long value) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.writeBytes(proto);
    writeVarint(out, ((long) number << 3));
    writeVarint(out, value);
    return out.toByteArray();
  }

  private static void writeVarint(ByteArrayOutputStream out, long value) {
    long rest = value;
    while ((rest & ~0x7FL) != 0) {
      out.write((int) ((rest & 0x7F) | 0x80));
      rest >>>= 7;
    }
    out.write((int) rest);
  }
}
