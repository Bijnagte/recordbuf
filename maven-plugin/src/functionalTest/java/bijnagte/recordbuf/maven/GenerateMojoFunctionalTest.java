package bijnagte.recordbuf.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Runs the real plugin, from its jar, against a stub generator in a scratch project and a scratch
 * local repository.
 */
class GenerateMojoFunctionalTest {
  private static final String PROTO = "syntax = \"proto3\";\npackage p;\nmessage Pet {}\n";

  @TempDir static Path sandbox;

  private static Path repository;

  @TempDir Path projectDir;

  @BeforeAll
  static void installThePluginAndTheStub() throws IOException {
    repository = sandbox.resolve("repo");
    TestProject.installPlugin(repository);
  }

  private TestProject project() {
    return new TestProject(projectDir, repository);
  }

  private static String args(TestProject project, String generated) throws IOException {
    return Files.readString(
        project.root().resolve("target").resolve(generated).resolve("stub/args.txt"));
  }

  @Test
  void generatesWithTheExpectedCommandLineAndRegistersTheOutputs() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <avro>true</avro>\n"
                    + "          <viewSuffix>Shape</viewSuffix>\n"
                    + "          <options><option>view_suffix=Raw</option></options>\n"
                    + "          <includeDirectories><dir>"
                    + projectDir.resolve("shared")
                    + "</dir></includeDirectories>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO)
            .file("shared/lib.proto", "syntax = \"proto3\";\npackage lib;\nmessage Lib {}\n");
    TestProject.Result result = project.run("generate-sources");
    assertTrue(result.succeeded(), result.output());

    Path target = projectDir.resolve("target");
    assertTrue(Files.exists(target.resolve("generated-sources/recordbuf/stub/PetStub.java")));
    String argv = args(project, "generated-resources/recordbuf");
    List<String> lines = argv.lines().toList();
    assertEquals("generate", lines.get(0));
    assertTrue(lines.contains("-I"), argv);
    assertTrue(lines.contains(projectDir.resolve("shared").toString()), argv);
    assertTrue(lines.contains("--protoc"), argv);
    assertTrue(lines.contains("--out"), argv);
    assertTrue(lines.contains("--resources-out"), argv);
    assertFalse(lines.contains("--protobuf-java-out"), argv);
    // The typed flag comes first, then the typed view naming, then the raw option: a later key
    // wins.
    int avro = lines.indexOf("--avro=true");
    int typed = lines.indexOf("view_suffix=Shape");
    int raw = lines.indexOf("view_suffix=Raw");
    assertTrue(avro > 0 && typed > avro && raw > typed, argv);
    assertEquals("--", lines.get(lines.size() - 2));
    // The project directory may be reached through a symlink (macOS /var): compare real paths.
    assertEquals(
        projectDir.toRealPath().resolve("src/main/proto").toString(),
        Path.of(lines.get(lines.size() - 1)).toRealPath().toString());
  }

  @Test
  void protoModeBothGeneratesProtobufJavaIntoItsOwnDirectory() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <protoMode>both</protoMode>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertTrue(result.succeeded(), result.output());

    String argv = args(project, "generated-resources/recordbuf");
    assertTrue(argv.contains("--proto-mode=both"), argv);
    assertTrue(argv.contains("--protobuf-java-out"), argv);
    assertTrue(
        Files.exists(projectDir.resolve("target/generated-sources/recordbuf/stub/PetStub.java")));
    assertTrue(
        Files.exists(
            projectDir.resolve(
                "target/generated-sources/recordbuf-protobuf-java/stubpj/PetProto.java")));
    // Avro stays at its direct default: a wrapper, not a converter.
    assertTrue(
        Files.exists(projectDir.resolve("target/generated-sources/recordbuf/stub/PetAvro.java")));
  }

  @Test
  void avroModeNativeGeneratesTheConverterAndNoWrapper() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <avroMode>native</avroMode>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertTrue(result.succeeded(), result.output());

    String argv = args(project, "generated-resources/recordbuf");
    assertTrue(argv.contains("--avro-mode=native"), argv);
    assertFalse(argv.contains("--protobuf-java-out"), argv);
    assertTrue(
        Files.exists(
            projectDir.resolve("target/generated-sources/recordbuf/stub/PetAvroConverter.java")));
    assertFalse(
        Files.exists(projectDir.resolve("target/generated-sources/recordbuf/stub/PetAvro.java")));
  }

  @Test
  void unsetModesGenerateDirectOutputOnly() throws Exception {
    TestProject project = project().defaultPom().file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertTrue(result.succeeded(), result.output());

    String argv = args(project, "generated-resources/recordbuf");
    assertFalse(argv.contains("--proto-mode"), argv);
    assertFalse(argv.contains("--avro-mode"), argv);
    assertFalse(argv.contains("--protobuf-java-out"), argv);
    assertTrue(
        Files.exists(projectDir.resolve("target/generated-sources/recordbuf/stub/PetAvro.java")));
    assertFalse(
        Files.exists(
            projectDir.resolve(
                "target/generated-sources/recordbuf-protobuf-java/stubpj/PetProto.java")));
  }

  @Test
  void anInvalidProtoModeFailsNamingTheAllowedValues() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <protoMode>sideways</protoMode>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("protoMode"), result.output());
    assertTrue(result.output().contains("direct, native or both"), result.output());
  }

  @Test
  void settingAvroNativeFailsNamingAvroMode() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <avroNative>true</avroNative>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("avroNative"), result.output());
    assertTrue(result.output().contains("avroMode"), result.output());
  }

  @Test
  void settingProtobufJavaFailsNamingProtoMode() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <protobufJava>true</protobufJava>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("protobufJava"), result.output());
    assertTrue(result.output().contains("protoMode"), result.output());
  }

  @Test
  void aFailingGeneratorFailsTheBuildWithItsMessage() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <options><option>stub_fail=true</option></options>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("generation failed (exit code 1)"), result.output());
    assertTrue(result.output().contains("stub generator failed on request"), result.output());
  }

  @Test
  void noProtoDirectorySkipsWithoutFailing() throws Exception {
    TestProject.Result result = project().defaultPom().run("generate-test-sources");
    assertTrue(result.succeeded(), result.output());
    assertTrue(result.output().contains("no .proto files"), result.output());
    assertFalse(Files.exists(projectDir.resolve("target/generated-sources/recordbuf/stub")));
  }

  @Test
  void aDeletedProtoLeavesNoOutputAfterTheNextRun() throws Exception {
    TestProject project = project().defaultPom().file("src/main/proto/p/pet.proto", PROTO);
    assertTrue(project.run("generate-sources").succeeded());
    Path pet = projectDir.resolve("target/generated-sources/recordbuf/stub/PetStub.java");
    assertTrue(Files.exists(pet));

    Files.delete(projectDir.resolve("src/main/proto/p/pet.proto"));
    project.file(
        "src/main/proto/p/owner.proto", "syntax = \"proto3\";\npackage p;\nmessage Owner {}\n");
    assertTrue(project.run("generate-sources").succeeded());
    assertFalse(Files.exists(pet));
    assertTrue(
        Files.exists(projectDir.resolve("target/generated-sources/recordbuf/stub/OwnerStub.java")));
  }

  @Test
  void theTestExecutionGeneratesTheTestProtosAndTheTestCompileSeesThem() throws Exception {
    TestProject project =
        project()
            .defaultPom()
            .file(
                "src/test/proto/t/fixture.proto",
                "syntax = \"proto3\";\npackage t;\nmessage Fixture {}\n")
            .file(
                "src/test/java/t/UsesStub.java",
                "package t;\npublic class UsesStub { String v = stub.FixtureStub.VARIANT; }\n");
    TestProject.Result result = project.run("test-compile");
    assertTrue(result.succeeded(), result.output());
    assertTrue(
        Files.exists(
            projectDir.resolve("target/generated-test-sources/recordbuf/stub/FixtureStub.java")));
    assertTrue(Files.exists(projectDir.resolve("target/test-classes/t/UsesStub.class")));
    // Built from segments, so the expected path uses the platform's separator (src\test\proto on
    // Windows), as the plugin passes it.
    String testArgs = args(project, "generated-test-resources/recordbuf");
    assertTrue(testArgs.contains(Path.of("src", "test", "proto").toString()), testArgs);
  }

  @Test
  void aGeneratorWithoutTheEntryPointNamesTheRequiredVersion() throws Exception {
    Path jar = StubGenerator.withoutEntryPoint(sandbox.resolve("no-entry.jar"));
    TestProject.installGenerator(repository, "0.0.0-no-entry", jar);
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "",
                TestProject.generatorDependency("0.0.0-no-entry"))
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("has no embedded entry point"), result.output());
    assertTrue(result.output().contains("needs recordbuf-generator"), result.output());
  }

  @Test
  void aPluginDependencyOverridesTheGeneratorVersion() throws Exception {
    Path stub = StubGenerator.build(sandbox.resolve("stub-override.jar"), "override");
    TestProject.installGenerator(repository, "0.0.0-override", stub);
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "",
                TestProject.generatorDependency("0.0.0-override"))
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertTrue(result.succeeded(), result.output());
    assertEquals(
        "override\n",
        Files.readString(
            projectDir.resolve("target/generated-resources/recordbuf/stub/variant.txt")));
  }

  @Test
  void anUnsupportedPlatformFailsWithTheProtocOverrideHint() throws Exception {
    TestProject project = project().defaultPom().file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result =
        project.run(Map.of("MAVEN_OPTS", "-Dos.name=Plan9 -Dos.arch=riscv"), "generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(
        result.output().contains("protoc publishes no binary for this platform"), result.output());
    assertTrue(result.output().contains("<protoc>"), result.output());
  }

  @Test
  void aJavaOlderThanTheGeneratorNeedsFailsBeforeTheForkWithTheOverrideHint() throws Exception {
    Assumptions.assumeFalse(System.getProperty("os.name").startsWith("Windows"));
    Path fakeJava = projectDir.resolve("fake-java");
    Files.writeString(fakeJava, "#!/bin/sh\necho '    java.specification.version = 17' >&2\n");
    assertTrue(fakeJava.toFile().setExecutable(true));
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <javaExecutable>" + fakeJava + "</javaExecutable>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("needs Java 25 or newer"), result.output());
    assertTrue(result.output().contains("is Java 17"), result.output());
  }

  @Test
  void aSecondRunWithNothingChangedGeneratesNothingButStillRegistersTheOutputs() throws Exception {
    TestProject project =
        project()
            .defaultPom()
            .file("src/main/proto/p/pet.proto", PROTO)
            .file(
                "src/main/java/app/Main.java",
                "package app;\npublic class Main { String v = stub.PetStub.VARIANT; }\n");
    TestProject.Result first = project.run("compile");
    assertTrue(first.succeeded(), first.output());
    assertFalse(first.output().contains("up to date"), first.output());
    Path generated = projectDir.resolve("target/generated-sources/recordbuf/stub/PetStub.java");
    long stamp = Files.getLastModifiedTime(generated).toMillis();
    Thread.sleep(1100);

    TestProject.Result second = project.run("compile");
    assertTrue(second.succeeded(), second.output());
    assertTrue(second.output().contains("up to date, nothing generated"), second.output());
    // Not rewritten, yet on the compile path: the app that uses it compiled.
    assertEquals(stamp, Files.getLastModifiedTime(generated).toMillis());
    assertTrue(Files.exists(projectDir.resolve("target/classes/app/Main.class")));
  }

  @Test
  void aChangedProtoOrForceGeneratesAgain() throws Exception {
    TestProject project = project().defaultPom().file("src/main/proto/p/pet.proto", PROTO);
    assertTrue(project.run("generate-sources").succeeded());

    project.file(
        "src/main/proto/p/owner.proto", "syntax = \"proto3\";\npackage p;\nmessage Owner {}\n");
    TestProject.Result changed = project.run("generate-sources");
    assertTrue(changed.succeeded(), changed.output());
    assertFalse(changed.output().contains("up to date"), changed.output());
    assertTrue(
        Files.exists(projectDir.resolve("target/generated-sources/recordbuf/stub/OwnerStub.java")));

    assertTrue(project.run("generate-sources").output().contains("up to date"));
    TestProject.Result forced = project.run("generate-sources", "-Drecordbuf.force=true");
    assertTrue(forced.succeeded(), forced.output());
    assertFalse(forced.output().contains("up to date"), forced.output());
  }

  @Test
  void aDeletedOutputIsGeneratedAgainEvenWhenTheInputsAreTheSame() throws Exception {
    TestProject project = project().defaultPom().file("src/main/proto/p/pet.proto", PROTO);
    assertTrue(project.run("generate-sources").succeeded());
    Path generated = projectDir.resolve("target/generated-sources/recordbuf/stub/PetStub.java");
    Files.delete(generated);
    Files.delete(projectDir.resolve("target/generated-resources/recordbuf/stub/args.txt"));
    Files.delete(projectDir.resolve("target/generated-resources/recordbuf/stub/variant.txt"));
    TestProject.Result again = project.run("generate-sources");
    assertTrue(again.succeeded(), again.output());
    assertFalse(again.output().contains("up to date"), again.output());
    assertTrue(Files.exists(generated));
  }

  @Test
  void twoExecutionsWritingToTheSameDirectoryFailInsteadOfErasingEachOther() throws Exception {
    TestProject project =
        project()
            .pom("              <goal>generate</goal>\n", "", "")
            .file("src/main/proto/p/pet.proto", PROTO);
    // A second execution of the same goal with the default output directory.
    String pom = Files.readString(projectDir.resolve("pom.xml"));
    String secondExecution =
        """
          <execution>
            <id>second</id>
            <goals>
              <goal>generate</goal>
            </goals>
          </execution>
        </executions>\
        """;
    Files.writeString(
        projectDir.resolve("pom.xml"), pom.replace("        </executions>", secondExecution));
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("already writes to"), result.output());
    assertTrue(result.output().contains("javaOutputDirectory"), result.output());
  }

  /** As when another plugin forks the lifecycle, or with more than one phase. */
  @Test
  void theSameExecutionCanRunTwiceInOneBuild() throws Exception {
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <resourcesOutputDirectory>gen/resources</resourcesOutputDirectory>\n",
                "")
            .file("src/main/proto/p/pet.proto", PROTO);
    TestProject.Result result = project.run("generate-sources", "process-resources");
    assertTrue(result.succeeded(), result.output());
    assertTrue(result.output().contains("up to date"), result.output());
    assertTrue(Files.exists(projectDir.resolve("target/classes/stub/args.txt")));
  }

  @Test
  void anOutputDirectoryWithHandWrittenSourcesIsRefusedAndKept() throws Exception {
    // No proto: a run that has nothing to generate empties its outputs too.
    TestProject project =
        project()
            .pom(
                "              <goal>generate</goal>\n",
                "          <javaOutputDirectory>src/main/java</javaOutputDirectory>\n",
                "")
            .file("src/main/java/app/Main.java", "package app;\npublic class Main {}\n");
    TestProject.Result result = project.run("generate-sources");
    assertFalse(result.succeeded(), result.output());
    assertTrue(result.output().contains("cannot be an output directory"), result.output());
    assertTrue(Files.exists(projectDir.resolve("src/main/java/app/Main.java")));
  }

  @Test
  void aFullPackageRunPutsTheGeneratedClassesAndResourcesInTheJar() throws Exception {
    TestProject project =
        project()
            .defaultPom()
            .file("src/main/proto/p/pet.proto", PROTO)
            .file(
                "src/main/java/app/Main.java",
                "package app;\npublic class Main { String v = stub.PetStub.VARIANT; }\n");
    TestProject.Result result = project.run("package");
    assertTrue(result.succeeded(), result.output());
    try (JarFile jar = new JarFile(projectDir.resolve("target/app-1.jar").toFile())) {
      assertTrue(jar.getEntry("stub/PetStub.class") != null, "generated class missing");
      assertTrue(jar.getEntry("app/Main.class") != null, "app class missing");
      assertTrue(jar.getEntry("stub/args.txt") != null, "generated resource missing");
    }
  }
}
