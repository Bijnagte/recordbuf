package bijnagte.recordbuf.fixture.fuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import bijnagte.recordbuf.fixture.all.rec.Scalars;
import bijnagte.recordbuf.fixture.golden.format.ReferenceTypes;
import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import com.google.protobuf.Descriptors.Descriptor;
import com.google.protobuf.Descriptors.FieldDescriptor;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.UnknownFieldSet;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Mutated messages against every generated codec, with protobuf-java as the reference. Whatever the
 * bytes, a decode returns a record, or throws an {@link IOException} or a {@link
 * RecordViolationException}; and it accepts exactly what protobuf-java accepts, apart from the
 * differences {@link #allowed} lists.
 *
 * <p>The seed is fixed, so a failure repeats. {@code -Drecordbuf.fuzz.iterations} and {@code
 * -Drecordbuf.fuzz.seed} run more or other inputs.
 */
class DecoderFuzzTest {

  private static final int ITERATIONS = Integer.getInteger("recordbuf.fuzz.iterations", 2_000);
  private static final long SEED = Long.getLong("recordbuf.fuzz.seed", 20261223L);

  /**
   * protobuf-java's error for a varint of more than ten bytes. It depends on how the varint is
   * read, not on the message: the same bytes pass in one field and fail in another, skipped one.
   */
  private static final String LONG_VARINT = "malformed varint.";

  /** The messages whose values are compared too: closed enums and the group encoding. */
  private static final Set<String> COMPARED =
      Set.of(
          "bijnagte.recordbuf.fixture.legacy.ClosedEnums",
          "bijnagte.recordbuf.fixture.delimited.Node",
          "bijnagte.recordbuf.fixture.proto2.Legacy",
          "protobuf_test_messages.proto2.TestAllTypesProto2");

  /** The generated decoder of one message and protobuf-java's default instance of it. */
  private record Codec(String name, Method decode, Method encode, Message reference) {}

  @Test
  void everyDecoderFailsCleanlyAndAgreesWithProtobufJava() throws Exception {
    List<Codec> codecs = codecs();
    List<byte[]> corpus = corpus();
    assertFalse(codecs.isEmpty(), "no generated records found");
    assertFalse(corpus.isEmpty(), "no golden messages found");
    Random random = new Random(SEED);
    Map<String, String> failures = new TreeMap<>();

    for (Codec codec : codecs) {
      for (int i = 0; i < ITERATIONS; i++) {
        byte[] message = mutate(corpus, random);
        String failure = check(codec, message);
        if (failure != null) {
          String example = codec.name() + " " + HexFormat.of().formatHex(message);
          failures.merge(failure, example, (a, b) -> a.length() <= b.length() ? a : b);
        }
      }
    }

    assertEquals(Map.of(), failures, "failures by kind, each with its shortest message");
  }

  /** What is wrong with the decode of {@code message}, or null. */
  private static @Nullable String check(Codec codec, byte[] message) throws IllegalAccessException {
    String rejection = rejection(codec.reference(), message);
    Object decoded;
    try {
      decoded = codec.decode().invoke(null, (Object) message);
    } catch (InvocationTargetException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RecordViolationException) {
        return null; // Well-formed or not, a constraint the schema declares failed first.
      }
      if (!(cause instanceof IOException)) {
        return allowed(cause) ? null : "threw " + withoutNumbers(cause);
      }
      if (rejection == null
          && String.valueOf(cause.getMessage()).contains("UTF-8")
          && hasUncheckedString(codec.reference().getDescriptorForType(), new HashSet<>())) {
        return null; // A String cannot hold such bytes, so recordbuf rejects what the schema
        // allows.
      }
      return rejection == null && !allowed(cause)
          ? "rejects what protobuf-java accepts: " + withoutNumbers(cause)
          : null;
    }
    // protobuf-java reads a varint of more than ten bytes in a field, but rejects it in one it
    // skips.
    if (rejection != null
        && !rejection.endsWith(LONG_VARINT)
        && !canDiscardUnread(codec.reference().getDescriptorForType(), new HashSet<>())) {
      return "accepts what protobuf-java rejects";
    }
    try {
      byte[] encoded = (byte[]) codec.encode().invoke(decoded);
      if (rejection(codec.reference(), encoded) != null) {
        return "encodes an invalid message";
      }
      return COMPARED.contains(codec.reference().getDescriptorForType().getFullName())
              && rejection == null
              && !withoutMaps(codec.reference(), message)
                  .equals(withoutMaps(codec.reference(), encoded))
          ? "changes the value of the message"
          : null;
    } catch (InvocationTargetException e) {
      return "threw on encode " + withoutNumbers(e.getCause());
    }
  }

  /**
   * The intended differences: a time outside the range of {@code java.time}, a tag varint that does
   * not fit 32 bits (protobuf-java cuts it off), and the fixture whose format type no test
   * registers.
   */
  private static boolean allowed(Throwable cause) {
    String message = String.valueOf(cause.getMessage());
    return message.endsWith("is out of the range of its Java type")
        || message.endsWith("tag varint is out of range.")
        || message.endsWith(LONG_VARINT)
        || message.startsWith("no recordbuf format is registered");
  }

  /**
   * Whether the message has, at any depth, a oneof with a message member. The occurrences of such a
   * member after its first are decoded at the end, and not at all when another member replaced it,
   * so what is wrong inside them goes unnoticed; protobuf-java reads them first.
   */
  private static boolean canDiscardUnread(Descriptor message, Set<Descriptor> seen) {
    if (!seen.add(message)) {
      return false;
    }
    for (FieldDescriptor field : message.getFields()) {
      if (field.getJavaType() == FieldDescriptor.JavaType.MESSAGE
          && (field.getRealContainingOneof() != null
              || canDiscardUnread(field.getMessageType(), seen))) {
        return true;
      }
    }
    return false;
  }

  /** Whether the message has, at any depth, a string field with UTF-8 validation turned off. */
  private static boolean hasUncheckedString(Descriptor message, Set<Descriptor> seen) {
    return seen.add(message)
        && message.getFields().stream()
            .anyMatch(field ->
                (field.getType() == FieldDescriptor.Type.STRING && !field.needsUtf8Check())
                    || (field.getJavaType() == FieldDescriptor.JavaType.MESSAGE
                        && hasUncheckedString(field.getMessageType(), seen)));
  }

  private static String withoutNumbers(Throwable cause) {
    return cause.toString().replaceAll("[0-9]+", "N");
  }

  /** Why protobuf-java rejects {@code message}, or null when it parses. */
  private static @Nullable String rejection(Message reference, byte[] message) {
    try {
      reference.getParserForType().parseFrom(message);
      return null;
    } catch (InvalidProtocolBufferException e) {
      return String.valueOf(e.getMessage());
    }
  }

  /**
   * What protobuf-java reads, without the maps: of a key that has a known value and a number the
   * enum lacks, recordbuf writes only the value, and protobuf-java keeps the number too.
   */
  private static Message withoutMaps(Message reference, byte[] message) {
    try {
      Message.Builder builder = reference.newBuilderForType().mergeFrom(message);
      UnknownFieldSet.Builder unknown = builder.getUnknownFields().toBuilder();
      for (FieldDescriptor field : reference.getDescriptorForType().getFields()) {
        if (field.isMapField()) {
          builder.clearField(field);
          unknown.clearField(field.getNumber());
        }
      }
      return builder.setUnknownFields(unknown.build()).build();
    } catch (InvalidProtocolBufferException e) {
      throw new IllegalStateException(e);
    }
  }

  /** A golden message with up to three bytes changed, added or cut, or another one appended. */
  private static byte[] mutate(List<byte[]> corpus, Random random) {
    byte[] message = corpus.get(random.nextInt(corpus.size())).clone();
    for (int left = random.nextInt(4); left > 0 && message.length > 0; left--) {
      int at = random.nextInt(message.length);
      switch (random.nextInt(5)) {
        case 0 -> message[at] = (byte) random.nextInt();
        case 1 -> message[at] ^= (byte) (1 << random.nextInt(8));
        case 2 -> message = Arrays.copyOf(message, at);
        case 3 -> {
          byte[] longer = Arrays.copyOf(message, message.length + 1);
          System.arraycopy(message, at, longer, at + 1, message.length - at);
          longer[at] = (byte) random.nextInt();
          message = longer;
        }
        default -> {
          byte[] other = corpus.get(random.nextInt(corpus.size()));
          byte[] both = Arrays.copyOf(message, message.length + other.length);
          System.arraycopy(other, 0, both, message.length, other.length);
          message = both;
        }
      }
    }
    return message;
  }

  /** The protobuf goldens, but not the few large ones, which only make the run slow. */
  private static List<byte[]> corpus() throws Exception {
    Path goldens = Path.of(DecoderFuzzTest.class.getResource("/golden").toURI());
    List<byte[]> corpus = new ArrayList<>();
    try (Stream<Path> files = Files.walk(goldens)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".pb.hex")).sorted().toList()) {
        String hex = Files.readString(file).replaceAll("\\s", "");
        if (hex.length() < 8_000) {
          corpus.add(HexFormat.of().parseHex(hex));
        }
      }
    }
    return corpus;
  }

  /** Every generated record that has a protobuf-java class. */
  private static List<Codec> codecs() throws Exception {
    Path root = Path.of(Scalars.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    List<Codec> codecs = new ArrayList<>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.sorted().toList()) {
        String name = root.relativize(file).toString().replace('\\', '/').replace('/', '.');
        if (!name.contains(".rec.") || !name.endsWith(".class") || name.contains("$")) {
          continue;
        }
        Class<?> record = Class.forName(name.substring(0, name.length() - ".class".length()));
        // An enum has no codec, and the records of a sealed message have that of its interface.
        if (Stream.of(record.getDeclaredMethods())
            .noneMatch(m -> m.getName().equals("fromBytes"))) {
          continue;
        }
        Class<?> reference = ReferenceTypes.referenceFor(record).orElseThrow();
        codecs.add(
            new Codec(
                record.getSimpleName(),
                record.getMethod("fromBytes", byte[].class),
                record.getMethod("toByteArray"),
                (Message) reference.getMethod("getDefaultInstance").invoke(null)));
      }
    }
    return codecs;
  }
}
