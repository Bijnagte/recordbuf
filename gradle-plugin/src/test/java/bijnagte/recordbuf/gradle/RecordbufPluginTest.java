package bijnagte.recordbuf.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;

class RecordbufPluginTest {

  private static Project project() {
    Project project = ProjectBuilder.builder().build();
    project.getPluginManager().apply("java");
    project.getPluginManager().apply(RecordbufPlugin.class);
    return project;
  }

  private static RecordbufExtension recordbuf(Project project) {
    return project.getExtensions().getByType(RecordbufExtension.class);
  }

  private static List<String> flags(Project project, String task) {
    return project.getTasks().named(task, RecordbufGenerate.class).get().getGeneratorFlags().get();
  }

  @Test
  void namesFollowTheSourceSet() {
    Project project = project();

    for (String configuration :
        List.of(
            "recordbufGenerator", "recordbufProtoc", "recordbufImport", "testRecordbufImport")) {
      assertNotNull(project.getConfigurations().findByName(configuration), configuration);
    }
    for (String task :
        List.of(
            "generateRecordbuf",
            "generateTestRecordbuf",
            "extractRecordbufImports",
            "extractTestRecordbufImports")) {
      assertNotNull(project.getTasks().findByName(task), task);
    }
    assertEquals(
        List.of("main", "test"),
        recordbuf(project).getSourceSets().getNames().stream().sorted().toList());
  }

  @Test
  void unsetPropertiesPassNoFlag() {
    Project project = project();

    assertEquals(List.of(), flags(project, "generateRecordbuf"));
    assertEquals(List.of(), flags(project, "generateTestRecordbuf"));
  }

  @Test
  void aRawOptionFollowsTheTypedFlagSoTheCliResolvesTheClash() {
    Project project = project();
    recordbuf(project).getGraphql().set(true);
    recordbuf(project).option("graphql=off");

    assertEquals(
        List.of("--graphql=true", "--opt", "graphql=off"), flags(project, "generateRecordbuf"));
  }

  @Test
  void aSourceSetOverridesTheProjectAvroMode() {
    Project project = project();
    RecordbufExtension recordbuf = recordbuf(project);
    recordbuf.getAvroMode().set("native");
    RecordbufSourceSet test = recordbuf.getSourceSets().getByName("test");
    test.getAvroMode().set("direct");

    assertEquals(List.of("--avro-mode=native"), flags(project, "generateRecordbuf"));
    assertEquals(List.of("--avro-mode=direct"), flags(project, "generateTestRecordbuf"));
  }

  @Test
  void aSourceSetOverridesTheProjectProtoMode() {
    Project project = project();
    RecordbufExtension recordbuf = recordbuf(project);
    recordbuf.getProtoMode().set("both");
    RecordbufSourceSet test = recordbuf.getSourceSets().getByName("test");
    test.getProtoMode().set("direct");

    assertEquals(List.of("--proto-mode=both"), flags(project, "generateRecordbuf"));
    assertEquals(List.of("--proto-mode=direct"), flags(project, "generateTestRecordbuf"));
  }

  @Test
  void viewNamingGoesThroughOpt() {
    Project project = project();
    recordbuf(project).getViewPrefix().set("I");
    recordbuf(project).getViewSuffix().set("Shape");

    assertEquals(
        List.of("--opt", "view_prefix=I", "--opt", "view_suffix=Shape"),
        flags(project, "generateRecordbuf"));
  }

  @Test
  void everyTypedPropertyHasItsFlag() {
    Project project = project();
    RecordbufExtension recordbuf = recordbuf(project);
    recordbuf.getAvro().set(false);
    recordbuf.getAvroLogicalTypes().set(true);
    recordbuf.getAvroMode().set("native");
    recordbuf.getGraphql().set(true);
    recordbuf.getGraphqlPlainTypes().set("java.util.UUID+java.net.URI");
    recordbuf.getGrpc().set(false);
    recordbuf.getJackson().set(false);
    recordbuf.getJsonSchema().set(true);
    recordbuf.getJsonSchemaVersion().set("2020-12");
    recordbuf.getMicronautSerde().set(true);
    recordbuf.getNativeImage().set(true);
    recordbuf.getPackageSuffix().set("rec");
    recordbuf.getProtoMode().set("both");

    assertEquals(
        List.of(
            "--avro=false",
            "--avro-logical-types=true",
            "--avro-mode=native",
            "--graphql=true",
            "--graphql-plain-types=java.util.UUID+java.net.URI",
            "--grpc=false",
            "--jackson=false",
            "--jsonschema=true",
            "--jsonschema-version=2020-12",
            "--micronaut-serde=true",
            "--native-image=true",
            "--package-suffix=rec",
            "--proto-mode=both"),
        flags(project, "generateRecordbuf"));
  }

  @Test
  void aSourceSetOverridesTheProjectValueAndAddsItsOwnOptionsLast() {
    Project project = project();
    RecordbufExtension recordbuf = recordbuf(project);
    recordbuf.getGraphql().set(true);
    recordbuf.option("a=1");
    RecordbufSourceSet test = recordbuf.getSourceSets().getByName("test");
    test.getGraphql().set(false);
    test.option("b=2");

    assertEquals(List.of("--graphql=true", "--opt", "a=1"), flags(project, "generateRecordbuf"));
    assertEquals(
        List.of("--graphql=false", "--opt", "a=1", "--opt", "b=2"),
        flags(project, "generateTestRecordbuf"));
  }

  @Test
  void protoModeSetsItsOutputDirectory() {
    Project project = project();
    RecordbufGenerate main =
        project.getTasks().named("generateRecordbuf", RecordbufGenerate.class).get();
    assertEquals(false, main.getProtobufJavaOutputDir().isPresent());

    recordbuf(project).getProtoMode().set("direct");
    assertEquals(false, main.getProtobufJavaOutputDir().isPresent());

    recordbuf(project).getProtoMode().set("both");
    assertEquals(
        project.file("build/generated/sources/recordbuf/main/protobuf-java"),
        main.getProtobufJavaOutputDir().get().getAsFile());

    recordbuf(project).getProtoMode().set("native");
    assertEquals(
        project.file("build/generated/sources/recordbuf/main/protobuf-java"),
        main.getProtobufJavaOutputDir().get().getAsFile());
  }

  @Test
  void aSourceSetProtoModeFallsBackToTheProjectWideMode() {
    Project project = project();
    recordbuf(project).getProtoMode().set("both");
    RecordbufGenerate test =
        project.getTasks().named("generateTestRecordbuf", RecordbufGenerate.class).get();
    assertEquals(
        project.file("build/generated/sources/recordbuf/test/protobuf-java"),
        test.getProtobufJavaOutputDir().get().getAsFile());

    recordbuf(project).getSourceSets().getByName("test").getProtoMode().set("direct");
    assertEquals(false, test.getProtobufJavaOutputDir().isPresent());
  }

  @Test
  void anInvalidProtoModeNamesTheAllowedValues() {
    Project project = project();
    recordbuf(project).getProtoMode().set("sideways");

    RuntimeException e =
        assertThrows(RuntimeException.class, () -> flags(project, "generateRecordbuf"));
    String chain = causeChain(e);
    assertTrue(chain.contains("protoMode"), chain);
    assertTrue(chain.contains("direct, native or both"), chain);
  }

  @Test
  void anInvalidAvroModeNamesTheAllowedValues() {
    Project project = project();
    recordbuf(project).getAvroMode().set("both");

    RuntimeException e =
        assertThrows(RuntimeException.class, () -> flags(project, "generateRecordbuf"));
    String chain = causeChain(e);
    assertTrue(chain.contains("avroMode"), chain);
    assertTrue(chain.contains("direct or native"), chain);
  }

  private static String causeChain(Throwable e) {
    StringBuilder chain = new StringBuilder();
    for (Throwable t = e; t != null; t = t.getCause()) {
      chain.append(String.valueOf(t.getMessage())).append('\n');
    }
    return chain.toString();
  }

  @Test
  void settingAvroNativeNamesAvroMode() {
    RecordbufExtension recordbuf = recordbuf(project());

    GradleException e = assertThrows(GradleException.class, () -> recordbuf.setAvroNative(true));
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("avroNative"), message);
    assertTrue(message.contains("avroMode"), message);
  }

  @Test
  void settingProtobufJavaNamesProtoMode() {
    RecordbufExtension recordbuf = recordbuf(project());

    GradleException e = assertThrows(GradleException.class, () -> recordbuf.setProtobufJava(true));
    String message = String.valueOf(e.getMessage());
    assertTrue(message.contains("protobufJava"), message);
    assertTrue(message.contains("protoMode"), message);
  }

  @Test
  void anOptionWithoutKeyValueIsRejected() {
    RecordbufExtension recordbuf = recordbuf(project());

    assertThrows(IllegalArgumentException.class, () -> recordbuf.option("graphql"));
    assertThrows(IllegalArgumentException.class, () -> recordbuf.option("=on"));
  }
}
