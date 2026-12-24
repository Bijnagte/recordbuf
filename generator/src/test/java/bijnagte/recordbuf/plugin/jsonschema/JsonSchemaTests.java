package bijnagte.recordbuf.plugin.jsonschema;

import bijnagte.recordbuf.plugin.graphql.GraphQlFixtures;
import bijnagte.recordbuf.plugin.model.FileTable;
import bijnagte.recordbuf.plugin.model.InputTypes;
import bijnagte.recordbuf.plugin.model.ProtoFile;
import com.google.protobuf.DescriptorProtos.DescriptorProto;
import com.google.protobuf.DescriptorProtos.FileDescriptorProto;
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto;
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Schemas of hand-built files, with an input definition for every message that can have one. */
final class JsonSchemaTests {

  private static final JsonMapper MAPPER = JsonMapper.builder().build();

  private JsonSchemaTests() {}

  /** {@code file} with a service that takes each of its top-level messages as a request. */
  static FileDescriptorProto allInputs(FileDescriptorProto file) {
    ServiceDescriptorProto.Builder service = ServiceDescriptorProto.newBuilder().setName("Inputs");
    for (DescriptorProto m : file.getMessageTypeList()) {
      String type = "." + file.getPackage() + "." + m.getName();
      service.addMethod(
          MethodDescriptorProto.newBuilder()
              .setName("Take" + m.getName())
              .setInputType(type)
              .setOutputType(type));
    }
    return file.toBuilder().addService(service).build();
  }

  /** The document of the first of {@code files}, all of which one run generates. */
  static JsonNode document(Predicate<ProtoFile> emits, FileDescriptorProto... files) {
    FileTable table = GraphQlFixtures.table(files);
    Map<String, ProtoFile> models = new LinkedHashMap<>();
    for (FileDescriptorProto file : files) {
      models.put(file.getName(), GraphQlFixtures.load(file, files));
    }
    InputTypes inputs = InputTypes.of(table, models, InputTypes.Format.JSON_SCHEMA, f -> true);
    return MAPPER.readTree(
        JsonSchemaGenerator.generate(
            GraphQlFixtures.load(files[0], files),
            table,
            JsonSchemaVersion.latest(),
            emits,
            inputs));
  }

  static JsonNode document(FileDescriptorProto... files) {
    return document(f -> true, files);
  }

  static List<String> strings(JsonNode array) {
    return array.valueStream().map(JsonNode::asString).toList();
  }
}
