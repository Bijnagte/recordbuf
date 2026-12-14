package bijnagte.recordbuf.fixture.golden.format;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.apache.avro.Schema;
import org.apache.avro.generic.GenericDatumReader;
import org.apache.avro.generic.GenericDatumWriter;
import org.apache.avro.io.BinaryEncoder;
import org.apache.avro.io.Decoder;
import org.apache.avro.io.DecoderFactory;
import org.apache.avro.io.EncoderFactory;
import org.apache.avro.specific.SpecificDatumReader;

/**
 * Reads a golden through a writer schema whose record fields are in reverse order.
 *
 * <p>The golden datum is read generically under its own schema, resolved to the reversed schema,
 * written again under the reversed schema, and the result is read by a specific reader whose writer
 * schema is the reversed one and whose reader schema is the specific record's own. The reader then
 * sees fields in a different order than it declares them, which is the case a wrapper's decode
 * handles through {@code readFieldOrderIfDiff}. Every record schema reachable from the root is
 * reversed, so nested wrappers see it too.
 */
final class ReversedWriter {

  private ReversedWriter() {}

  /**
   * Returns {@code schema} with the fields of every record in reverse order. Enums, fixed types and
   * primitives are shared with the argument; recursive references stay recursive.
   */
  static Schema reverse(Schema schema) {
    return reverse(schema, new IdentityHashMap<>());
  }

  private static Schema reverse(Schema schema, Map<Schema, Schema> done) {
    Schema known = done.get(schema);
    if (known != null) {
      return known;
    }
    return switch (schema.getType()) {
      case RECORD -> {
        Schema copy =
            Schema.createRecord(
                schema.getName(), schema.getDoc(), schema.getNamespace(), schema.isError());
        done.put(schema, copy);
        List<Schema.Field> fields = new ArrayList<>();
        for (Schema.Field field : schema.getFields().reversed()) {
          fields.add(new Schema.Field(field, reverse(field.schema(), done)));
        }
        copy.setFields(fields);
        yield copy;
      }
      case ARRAY -> Schema.createArray(reverse(schema.getElementType(), done));
      case MAP -> Schema.createMap(reverse(schema.getValueType(), done));
      case UNION -> {
        List<Schema> branches = new ArrayList<>();
        for (Schema branch : schema.getTypes()) {
          branches.add(reverse(branch, done));
        }
        yield Schema.createUnion(branches);
      }
      default -> schema;
    };
  }

  /**
   * Reads a datum, given as a decoder over its encoding under {@code schema}, with a reader whose
   * writer schema is the reversed {@code schema}, using the specific reader of {@code schema} (so a
   * wrapper's own model).
   */
  static Object read(Schema schema, Decoder datum) throws IOException {
    Schema reversed = reverse(schema);
    Object generic = new GenericDatumReader<>(schema, reversed).read(null, datum);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    BinaryEncoder encoder = EncoderFactory.get().binaryEncoder(out, null);
    new GenericDatumWriter<Object>(reversed).write(generic, encoder);
    encoder.flush();
    return new SpecificDatumReader<Object>(reversed, schema)
        .read(null, DecoderFactory.get().binaryDecoder(out.toByteArray(), null));
  }
}
