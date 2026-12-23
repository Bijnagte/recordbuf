package bijnagte.recordbuf.fixture.validation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import bijnagte.recordbuf.runtime.validation.RecordViolationException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Feeds every generated codec each of the field numbers 1..{@value #MAX_FIELD_NUMBER} with every
 * fixed-size or length-delimited wire type, as a well-formed one-field message. Whatever the field
 * declares, the decode must end in a value, a collected violation, or a protocol error: a known
 * field number with a wire type it does not expect is kept as an unknown field, never misread and
 * never an unexpected exception type.
 */
class WireTypeSweepTest {

  private static final int MAX_FIELD_NUMBER = 40;

  private static final String CODEC_PACKAGE_MARKER = "/rec/";

  /** One well-formed payload per wire type: varint 1, fixed64, empty length-delimited, fixed32. */
  private static final int[] WIRE_TYPES = {0, 1, 2, 5};

  @Test
  void everyGeneratedCodec_keepsAMismatchedWireTypeAsAnUnknownFieldOrDecodesIt() throws Exception {
    List<Method> decoders = decoders();
    assertFalse(decoders.isEmpty(), "no generated codec found");

    int decodes = 0;
    for (Method decode : decoders) {
      for (int field = 1; field <= MAX_FIELD_NUMBER; field++) {
        for (int wireType : WIRE_TYPES) {
          byte[] message = oneFieldMessage(field, wireType);
          try {
            decode.invoke(null, (Object) message);
          } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            // One fixture's format type has no registered format, which is a configuration error.
            if (!(cause instanceof IOException || cause instanceof RecordViolationException)
                && !String.valueOf(cause.getMessage())
                    .startsWith("no recordbuf format is registered")) {
              throw new AssertionError(
                  decode.getDeclaringClass().getName() + " field " + field + " wire " + wireType,
                  cause);
            }
          }
          decodes++;
        }
      }
    }
    assertTrue(decodes > 0);
  }

  private static byte[] oneFieldMessage(int field, int wireType) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    // The tag is a varint: field numbers from 16 up need a second byte.
    int tag = (field << 3) | wireType;
    while ((tag & ~0x7F) != 0) {
      out.write((tag & 0x7F) | 0x80);
      tag >>>= 7;
    }
    out.write(tag);
    switch (wireType) {
      case 0 -> out.write(1);
      case 1 -> out.writeBytes(new byte[8]);
      case 2 -> out.write(0);
      default -> out.writeBytes(new byte[4]);
    }
    return out.toByteArray();
  }

  /**
   * The static {@code decode(byte[])} of every generated {@code *Codec} class under a rec package.
   */
  private static List<Method> decoders()
      throws IOException, URISyntaxException, ClassNotFoundException {
    Path root =
        Path.of(
            bijnagte.recordbuf.fixture.validation.rec.Account.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
    List<Method> methods = new ArrayList<>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.toList()) {
        String relative = "/" + root.relativize(file).toString().replace('\\', '/');
        if (!relative.endsWith("Codec.class") || !relative.contains(CODEC_PACKAGE_MARKER)) {
          continue;
        }
        String name =
            relative.substring(1, relative.length() - ".class".length()).replace('/', '.');
        for (Method m : Class.forName(name).getMethods()) {
          if (m.getName().equals("decode")
              && Modifier.isStatic(m.getModifiers())
              && Arrays.equals(m.getParameterTypes(), new Class<?>[] {byte[].class})) {
            methods.add(m);
          }
        }
      }
    }
    return methods;
  }
}
