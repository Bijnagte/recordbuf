package bijnagte.recordbuf.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarFile;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The plugin's wiring, built through TestKit against the stub generator (see {@link
 * StubGenerator}). The stub runs the resolved protoc, so every build also proves protoc is
 * executable on this machine.
 */
class RecordbufPluginFunctionalTest {
  private static final String PET_PROTO =
      """
      syntax = "proto3";
      package demo;
      option java_package = "demo";
      message Pet { string name = 1; }
      """;

  @TempDir static Path shared;
  static Path stubJar;

  @TempDir Path projectDir;

  @BeforeAll
  static void buildStub() throws IOException {
    stubJar = StubGenerator.build(shared.resolve("stub-generator.jar"), "A");
  }

  private TestProject project(String rest) throws IOException {
    return new TestProject(projectDir).kotlinBuild(stubJar, rest);
  }

  private static String proto(String pkg, String body) {
    return "syntax = \"proto3\";\npackage " + pkg + ";\n" + body + "\n";
  }

  // Covers AE1.
  @Test
  void nonJavaOutputIsPackagedAsAResourceWithNoCopyBlock() throws IOException {
    TestProject p =
        project("recordbuf { graphql = true }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO)
            .file(
                "src/main/java/demo/UsesStub.java",
                "package demo;\npublic class UsesStub { String v = stub.PetStub.VARIANT; }\n");

    BuildResult result = p.build("jar");

    assertEquals(TaskOutcome.SUCCESS, result.task(":generateRecordbuf").getOutcome());
    try (JarFile jar = new JarFile(p.path("build/libs/demo.jar").toFile())) {
      assertTrue(jar.getEntry("graphql/stub/pet.graphqls") != null, "the schema is in the jar");
      assertTrue(jar.getEntry("stub/PetStub.class") != null, "the record is compiled");
    }
  }

  // Covers AE2.
  @Test
  void aSourceSetOverridesTheProjectWideSetting() throws IOException {
    TestProject p =
        project(
                """
                recordbuf {
                    graphql = true
                    sourceSets {
                        named("test") { graphql = false }
                    }
                }
                """)
            .file("src/main/proto/demo/pet.proto", PET_PROTO)
            .file("src/test/proto/demo/vet.proto", proto("demo", "message Vet {}"));

    p.build("generateRecordbuf", "generateTestRecordbuf");

    assertTrue(p.stubArgs("main").contains("--graphql=true"), p.stubArgs("main").toString());
    assertTrue(p.stubArgs("test").contains("--graphql=false"), p.stubArgs("test").toString());
    assertTrue(p.exists("build/generated/resources/recordbuf/main/graphql/stub/pet.graphqls"));
    assertFalse(p.exists("build/generated/resources/recordbuf/test/graphql"));
  }

  @Test
  void typedPropertiesBecomeFlagsAndRawOptionsComeLast() throws IOException {
    TestProject p =
        project(
                """
                recordbuf {
                    graphql = true
                    viewSuffix = "Shape"
                    option("graphql=off")
                    sourceSets {
                        named("main") { option("package_suffix=x") }
                    }
                }
                """)
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    p.build("generateRecordbuf");

    List<String> args = p.stubArgs("main");
    List<String> flags = args.subList(args.indexOf("--graphql=true"), args.indexOf("--"));
    assertEquals(
        List.of(
            "--graphql=true",
            "--opt",
            "view_suffix=Shape",
            "--opt",
            "graphql=off",
            "--opt",
            "package_suffix=x"),
        flags);
    assertTrue(args.stream().noneMatch(a -> a.startsWith("--avro")), args.toString());
    assertFalse(args.contains("--protobuf-java-out"), args.toString());
  }

  @Test
  void avroModeNativeGeneratesTheConverterAndNoWrapper() throws IOException {
    TestProject p =
        project("recordbuf { avroMode = \"native\" }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    p.build("generateRecordbuf");

    String java = "build/generated/sources/recordbuf/main/java/stub/";
    assertTrue(p.stubArgs("main").contains("--avro-mode=native"), p.stubArgs("main").toString());
    assertTrue(p.exists(java + "PetAvroConverter.java"));
    assertFalse(p.exists(java + "PetAvro.java"));
  }

  @Test
  void avroModeDirectGeneratesTheWrapperAndNoConverter() throws IOException {
    TestProject p =
        project("recordbuf { avroMode = \"direct\" }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    p.build("generateRecordbuf");

    String java = "build/generated/sources/recordbuf/main/java/stub/";
    assertTrue(p.stubArgs("main").contains("--avro-mode=direct"), p.stubArgs("main").toString());
    assertFalse(p.exists(java + "PetAvroConverter.java"));
    assertTrue(p.exists(java + "PetAvro.java"));
  }

  @Test
  void avroModeUnsetGeneratesTheWrapperAndNoConverter() throws IOException {
    TestProject p = project("").file("src/main/proto/demo/pet.proto", PET_PROTO);

    p.build("generateRecordbuf");

    String java = "build/generated/sources/recordbuf/main/java/stub/";
    assertTrue(p.stubArgs("main").stream().noneMatch(a -> a.startsWith("--avro-mode")));
    assertFalse(p.exists(java + "PetAvroConverter.java"));
    assertTrue(p.exists(java + "PetAvro.java"));
  }

  @Test
  void protoModeBothGeneratesProtobufJavaIntoItsOwnDirectory() throws IOException {
    TestProject p =
        project("recordbuf { protoMode = \"both\" }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    p.build("generateRecordbuf");

    assertTrue(p.stubArgs("main").contains("--proto-mode=both"), p.stubArgs("main").toString());
    assertTrue(
        p.stubArgs("main").stream().anyMatch(a -> a.replace('\\', '/').endsWith("/protobuf-java")),
        p.stubArgs("main").toString());
    assertTrue(p.exists("build/generated/sources/recordbuf/main/java/stub/PetStub.java"));
    assertTrue(
        p.exists("build/generated/sources/recordbuf/main/protobuf-java/stubpj/PetProto.java"));
  }

  @Test
  void protoModeDirectGeneratesNoProtobufJavaOutputDirectory() throws IOException {
    TestProject p =
        project("recordbuf { protoMode = \"direct\" }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    p.build("generateRecordbuf");

    assertTrue(p.stubArgs("main").contains("--proto-mode=direct"), p.stubArgs("main").toString());
    assertFalse(p.stubArgs("main").contains("--protobuf-java-out"), p.stubArgs("main").toString());
    assertFalse(p.exists("build/generated/sources/recordbuf/main/protobuf-java"));
    assertTrue(p.exists("build/generated/sources/recordbuf/main/java/stub/PetStub.java"));
  }

  @Test
  void anInvalidProtoModeFailsNamingTheAllowedValues() throws IOException {
    TestProject p =
        project("recordbuf { protoMode = \"sideways\" }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.buildAndFail("generateRecordbuf");

    assertTrue(result.getOutput().contains("protoMode"), result.getOutput());
    assertTrue(result.getOutput().contains("direct, native or both"), result.getOutput());
  }

  @Test
  void anInvalidAvroModeFailsNamingTheAllowedValues() throws IOException {
    TestProject p =
        project("recordbuf { avroMode = \"both\" }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.buildAndFail("generateRecordbuf");

    assertTrue(result.getOutput().contains("avroMode"), result.getOutput());
    assertTrue(result.getOutput().contains("direct or native"), result.getOutput());
  }

  @Test
  void settingAvroNativeFailsAtConfigurationNamingAvroMode() throws IOException {
    TestProject p =
        project("recordbuf { avroNative = true }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.buildAndFail("generateRecordbuf");

    assertTrue(result.getOutput().contains("avroNative"), result.getOutput());
    assertTrue(result.getOutput().contains("avroMode"), result.getOutput());
  }

  @Test
  void settingProtobufJavaFailsAtConfigurationNamingProtoMode() throws IOException {
    TestProject p =
        project("recordbuf { protobufJava = true }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.buildAndFail("generateRecordbuf");

    assertTrue(result.getOutput().contains("protobufJava"), result.getOutput());
    assertTrue(result.getOutput().contains("protoMode"), result.getOutput());
  }

  // Covers AE3.
  @Test
  void coexistsWithTheProtobufPlugin() throws IOException {
    TestProject p = new TestProject(projectDir);
    p.file("settings.gradle.kts", "rootProject.name = \"demo\"\n")
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("com.google.protobuf") version "0.10.1"
                id("io.github.bijnagte.recordbuf")
            }
            repositories { mavenCentral() }
            dependencies {
                implementation("com.google.protobuf:protobuf-java:%1$s")
                recordbufGenerator(files("%2$s"))
            }
            protobuf { protoc { artifact = "com.google.protobuf:protoc:%1$s" } }
            val javaDirs = sourceSets.main.get().java.srcDirs
            tasks.register("printSrcDirs") {
                doLast { javaDirs.forEach { println("SRC " + it.invariantSeparatorsPath) } }
            }
            """
                .formatted(
                    System.getProperty("recordbuf.protocVersion"), TestProject.slashes(stubJar)))
        .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.build("compileJava", "printSrcDirs");

    assertEquals(TaskOutcome.SUCCESS, result.task(":generateProto").getOutcome());
    assertEquals(TaskOutcome.SUCCESS, result.task(":generateRecordbuf").getOutcome());
    List<String> srcDirs = result.getOutput().lines().filter(l -> l.startsWith("SRC ")).toList();
    assertEquals(srcDirs.size(), srcDirs.stream().distinct().count(), srcDirs.toString());
    assertEquals(
        1,
        srcDirs.stream()
            .filter(d -> d.replace('\\', '/').endsWith("/generated/sources/proto/main/java"))
            .count());
    assertEquals(
        1,
        srcDirs.stream()
            .filter(d -> d.replace('\\', '/').endsWith("/generated/sources/recordbuf/main/java"))
            .count());
    assertTrue(
        srcDirs.stream().noneMatch(d -> d.replace('\\', '/').endsWith("/protobuf-java")),
        srcDirs.toString());
    assertTrue(p.exists("build/classes/java/main/demo/PetOuterClass.class"));
    assertTrue(p.exists("build/classes/java/main/stub/PetStub.class"));
  }

  // Covers AE5.
  @Test
  void outputsOfADeletedProtoAreRemoved() throws IOException {
    TestProject p =
        project("recordbuf { graphql = true\n protoMode = \"both\" }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO)
            .file("src/main/proto/demo/vet.proto", proto("demo", "message Vet {}"));
    p.build("compileJava");
    String java = "build/generated/sources/recordbuf/main/java/stub/";
    String protobufJava = "build/generated/sources/recordbuf/main/protobuf-java/stubpj/";
    String resources = "build/generated/resources/recordbuf/main/graphql/stub/";
    assertTrue(p.exists(java + "VetStub.java"));
    assertTrue(p.exists(protobufJava + "VetProto.java"));
    assertTrue(p.exists(resources + "vet.graphqls"));
    assertTrue(p.exists("build/classes/java/main/stubpj/VetProto.class"));

    Files.delete(p.path("src/main/proto/demo/vet.proto"));
    p.build("compileJava");

    assertFalse(p.exists(java + "VetStub.java"));
    assertFalse(p.exists(protobufJava + "VetProto.java"));
    assertFalse(p.exists(resources + "vet.graphqls"));
    assertTrue(p.exists(java + "PetStub.java"));
    assertTrue(p.exists(protobufJava + "PetProto.java"));
    assertTrue(p.exists(resources + "pet.graphqls"));
  }

  @Test
  void aMissingDefaultDirectoryIsSkippedBesideAnAddedOne() throws IOException {
    TestProject p =
        project("recordbuf { sourceSets { named(\"main\") { srcDir(\"protos\") } } }\n")
            .file("protos/demo/pet.proto", PET_PROTO)
            .file("src/main/proto/notes.txt", "a directory with no protos\n");

    p.build("generateRecordbuf");

    assertEquals(List.of(p.path("protos").toString()), p.stubInputs("main"));
    assertTrue(p.exists("build/generated/sources/recordbuf/main/java/stub/PetStub.java"));
  }

  @Test
  void setSrcDirsReplacesTheDefault() throws IOException {
    TestProject p =
        project("recordbuf { sourceSets { named(\"main\") { setSrcDirs(listOf(\"protos\")) } } }\n")
            .file("protos/demo/pet.proto", PET_PROTO)
            .file("src/main/proto/demo/vet.proto", proto("demo", "message Vet {}"));

    p.build("generateRecordbuf");

    assertEquals(List.of(p.path("protos").toString()), p.stubInputs("main"));
  }

  @Test
  void theTestImportConfigurationIsImportableAndNotGenerated() throws IOException {
    Path shared = projectDir.resolve("libs/shared.jar");
    StubGenerator.jar(shared, List.of("shared/common.proto"), proto("shared", "message Id {}"));
    TestProject p =
        project(
                """
                dependencies { testRecordbufImport(files("libs/shared.jar")) }
                recordbuf { sourceSets { named("test") { include("more") } } }
                """)
            .file(
                "src/test/proto/demo/uses.proto",
                """
                syntax = "proto3";
                package demo;
                import "shared/common.proto";
                import "other/extra.proto";
                message Uses { shared.Id id = 1; other.Extra extra = 2; }
                """)
            .file("more/other/extra.proto", proto("other", "message Extra {}"));

    BuildResult result = p.build("generateTestRecordbuf");

    assertEquals(TaskOutcome.SUCCESS, result.task(":generateTestRecordbuf").getOutcome());
    assertTrue(p.exists("build/recordbuf/imports/test/shared/common.proto"));
    String java = "build/generated/sources/recordbuf/test/java/stub/";
    assertTrue(p.exists(java + "UsesStub.java"));
    assertFalse(p.exists(java + "CommonStub.java"));
    assertFalse(p.exists(java + "ExtraStub.java"));
    List<String> args = p.stubArgs("test");
    assertTrue(args.contains(p.path("build/recordbuf/imports/test").toString()), args.toString());
    assertTrue(args.contains(p.path("more").toString()), args.toString());
  }

  @Test
  void aSourceSetWithoutProtosIsSkipped() throws IOException {
    TestProject p =
        project("")
            .file("src/main/proto/demo/pet.proto", PET_PROTO)
            .file("src/test/java/demo/PetTest.java", "package demo;\nclass PetTest {}\n");

    BuildResult result = p.build("testClasses");

    assertEquals(TaskOutcome.NO_SOURCE, result.task(":generateTestRecordbuf").getOutcome());
    assertEquals(TaskOutcome.SUCCESS, result.task(":compileTestJava").getOutcome());
  }

  @Test
  void anUnchangedBuildIsUpToDateAndEachInputReruns() throws IOException {
    Path jar = StubGenerator.build(projectDir.resolve("gen/stub.jar"), "A");
    TestProject p =
        new TestProject(projectDir)
            .kotlinBuild(jar, "recordbuf { graphql = true }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);
    String task = ":generateRecordbuf";

    assertEquals(TaskOutcome.SUCCESS, p.build(task).task(task).getOutcome());
    assertEquals(TaskOutcome.UP_TO_DATE, p.build(task).task(task).getOutcome());

    p.file("src/main/proto/demo/pet.proto", PET_PROTO + "message Toy {}\n");
    assertEquals(TaskOutcome.SUCCESS, p.build(task).task(task).getOutcome());

    p.kotlinBuild(jar, "recordbuf { graphql = false }\n");
    assertEquals(TaskOutcome.SUCCESS, p.build(task).task(task).getOutcome());

    StubGenerator.build(jar, "B");
    assertEquals(TaskOutcome.SUCCESS, p.build(task).task(task).getOutcome());
    assertEquals(TaskOutcome.UP_TO_DATE, p.build(task).task(task).getOutcome());
  }

  // Worker daemons live for the build session, so the jar is replaced at its path between two
  // generate tasks of one build: without the content-hashed copy, the second task would reuse the
  // warm worker and run the classes it already loaded.
  @Test
  void aGeneratorRebuiltAtTheSamePathRunsItsNewClasses() throws IOException {
    Path jar = StubGenerator.build(projectDir.resolve("gen/stub.jar"), "first");
    Path next = StubGenerator.build(projectDir.resolve("gen/next.jar"), "second");
    TestProject p =
        new TestProject(projectDir)
            .kotlinBuild(
                jar,
                """
                val rebuild = tasks.register("rebuildGenerator") {
                    dependsOn("generateRecordbuf")
                    val from = file("%s")
                    val to = file("%s")
                    // Deletes the old jar and writes a new one at the same path.
                    doLast { from.copyTo(to, overwrite = true) }
                }
                tasks.named("generateTestRecordbuf") { dependsOn(rebuild) }
                """
                    .formatted(TestProject.slashes(next), TestProject.slashes(jar)))
            .file("src/main/proto/demo/pet.proto", PET_PROTO)
            .file("src/test/proto/demo/vet.proto", proto("demo", "message Vet {}"));

    p.build("generateTestRecordbuf");

    assertEquals(
        "first", p.read("build/generated/resources/recordbuf/main/stub/variant.txt").strip());
    assertEquals(
        "second", p.read("build/generated/resources/recordbuf/test/stub/variant.txt").strip());
  }

  @Test
  void theConfigurationCacheIsReusedAndTheTaskRunsFromIt() throws IOException {
    TestProject p =
        project("recordbuf { graphql = true }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO)
            .file("src/test/proto/demo/vet.proto", proto("demo", "message Vet {}"));

    BuildResult first = p.build("jar", "generateTestRecordbuf", "--configuration-cache");
    assertTrue(first.getOutput().contains("Configuration cache entry stored."), first.getOutput());

    // A changed proto is no configuration input, so the entry is reused and the task runs from it.
    p.file("src/main/proto/demo/pet.proto", PET_PROTO + "message Toy {}\n");
    BuildResult second = p.build("jar", "generateTestRecordbuf", "--configuration-cache");

    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    assertEquals(TaskOutcome.SUCCESS, second.task(":generateRecordbuf").getOutcome());
    assertEquals(TaskOutcome.UP_TO_DATE, second.task(":generateTestRecordbuf").getOutcome());
  }

  // The generator, protoc and the Java 25 toolchain must resolve only when a task runs: this
  // project has none of them available, and no protos, so every generate task is NO-SOURCE.
  @Test
  void aProjectWithoutProtosNeverResolvesTheGeneratorProtocOrToolchain() throws IOException {
    TestProject p = new TestProject(projectDir);
    p.file("settings.gradle.kts", "rootProject.name = \"demo\"\n")
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("io.github.bijnagte.recordbuf")
            }
            dependencies { recordbufGenerator("does.not:exist:1.0") }
            """)
        .file(
            "gradle.properties",
            """
            org.gradle.java.installations.auto-detect=false
            org.gradle.java.installations.auto-download=false
            """)
        .file("src/main/java/demo/Plain.java", "package demo;\npublic class Plain {}\n");

    BuildResult first = p.build("build", "--configuration-cache");
    BuildResult second = p.build("build", "--configuration-cache");

    assertEquals(TaskOutcome.NO_SOURCE, first.task(":generateRecordbuf").getOutcome());
    assertEquals(TaskOutcome.NO_SOURCE, first.task(":generateTestRecordbuf").getOutcome());
    assertTrue(first.getOutput().contains("Configuration cache entry stored."), first.getOutput());
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void outputsComeFromTheBuildCacheInARelocatedCopyOfTheProject(
      @TempDir Path cacheDir, @TempDir Path copyDir) throws IOException {
    TestProject p =
        project("recordbuf { graphql = true }\n").file("src/main/proto/demo/pet.proto", PET_PROTO);
    p.file(
        "settings.gradle.kts",
        "rootProject.name = \"demo\"\nbuildCache { local { directory = file(\"%s\") } }\n"
            .formatted(TestProject.slashes(cacheDir)));
    String task = ":generateRecordbuf";

    assertEquals(TaskOutcome.SUCCESS, p.build(task, "--build-cache").task(task).getOutcome());
    TestProject copy = p.copyTo(copyDir);

    assertEquals(TaskOutcome.FROM_CACHE, copy.build(task, "--build-cache").task(task).getOutcome());
    assertTrue(copy.exists("build/generated/resources/recordbuf/main/graphql/stub/pet.graphqls"));
  }

  @Test
  void importJarsWithTheSameProtoPathDoNotFailAndTheFirstWins() throws IOException {
    Path first = projectDir.resolve("libs/first.jar");
    Path second = projectDir.resolve("libs/second.jar");
    StubGenerator.jar(
        first, List.of("shared/common.proto", "a/only_a.proto"), proto("shared", "message A {}"));
    StubGenerator.jar(
        second, List.of("shared/common.proto", "b/only_b.proto"), proto("shared", "message B {}"));
    TestProject p =
        project(
                """
                dependencies {
                    recordbufImport(files("libs/first.jar"))
                    recordbufImport(files("libs/second.jar"))
                }
                """)
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.build("extractRecordbufImports", "generateRecordbuf");

    assertEquals(TaskOutcome.SUCCESS, result.task(":extractRecordbufImports").getOutcome());
    assertTrue(p.read("build/recordbuf/imports/main/shared/common.proto").contains("message A"));
    assertTrue(p.exists("build/recordbuf/imports/main/a/only_a.proto"));
    assertTrue(p.exists("build/recordbuf/imports/main/b/only_b.proto"));
  }

  @Test
  void aProtoFileAsASourceDirectoryFailsTheTaskWithAClearMessage() throws IOException {
    TestProject p =
        project("recordbuf { sourceSets { named(\"main\") { srcDir(\"one.proto\") } } }\n")
            .file("one.proto", PET_PROTO);

    BuildResult result = p.buildAndFail("generateRecordbuf");

    assertTrue(
        result
            .getOutput()
            .contains("recordbuf proto sources must be directories: " + p.path("one.proto")),
        result.getOutput());
  }

  private static final String PRINT_REQUESTED =
      """
      fun requested(name: String) =
          configurations.named(name).flatMap { it.incoming.resolutionResult.rootComponent }
      val generator = requested("recordbufGenerator")
      val protoc = requested("recordbufProtoc")
      tasks.register("printRequested") {
          doLast {
              generator.get().dependencies.forEach { println("GENERATOR " + it.requested.displayName) }
              protoc.get().dependencies.forEach { println("PROTOC " + it.requested.displayName) }
          }
      }
      """;

  private static List<String> requested(BuildResult result) {
    return result
        .getOutput()
        .lines()
        .filter(l -> l.startsWith("GENERATOR ") || l.startsWith("PROTOC "))
        .toList();
  }

  @Test
  void theDefaultGeneratorIsThePluginVersionAndProtocTheConfiguredVersion() throws IOException {
    TestProject p = new TestProject(projectDir);
    p.file("settings.gradle.kts", "rootProject.name = \"demo\"\n")
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("io.github.bijnagte.recordbuf")
            }
            recordbuf { protocVersion = "4.35.1" }
            """
                + PRINT_REQUESTED);

    BuildResult result = p.build("printRequested");

    assertEquals(
        List.of(
            "GENERATOR io.github.bijnagte.recordbuf:recordbuf-generator:"
                + System.getProperty("recordbuf.pluginVersion"),
            "PROTOC com.google.protobuf:protoc:4.35.1"),
        requested(result));
  }

  @Test
  void anExplicitGeneratorReplacesTheDefault() throws IOException {
    TestProject p = new TestProject(projectDir);
    p.file("settings.gradle.kts", "rootProject.name = \"demo\"\n")
        .file(
            "build.gradle.kts",
            """
            plugins {
                java
                id("io.github.bijnagte.recordbuf")
            }
            dependencies { recordbufGenerator("io.github.bijnagte.recordbuf:recordbuf-generator:9.9.9") }
            """
                + PRINT_REQUESTED);

    BuildResult result = p.build("printRequested");

    assertEquals(
        List.of(
            "GENERATOR io.github.bijnagte.recordbuf:recordbuf-generator:9.9.9",
            "PROTOC com.google.protobuf:protoc:" + System.getProperty("recordbuf.protocVersion")),
        requested(result));
  }

  @Test
  void aGeneratorFailureFailsTheTaskWithItsMessage() throws IOException {
    TestProject p =
        project("recordbuf { option(\"stub_fail=true\") }\n")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.buildAndFail("generateRecordbuf");

    assertTrue(result.getOutput().contains("exit code 1"), result.getOutput());
    assertTrue(result.getOutput().contains("stub generator failed on request"), result.getOutput());
  }

  @Test
  void aGeneratorWithoutTheEntryPointNamesTheMinimumVersion() throws IOException {
    Path jar = StubGenerator.withoutEntryPoint(projectDir.resolve("gen/old.jar"));
    TestProject p =
        new TestProject(projectDir)
            .kotlinBuild(jar, "")
            .file("src/main/proto/demo/pet.proto", PET_PROTO);

    BuildResult result = p.buildAndFail("generateRecordbuf");

    assertTrue(
        result
            .getOutput()
            .contains(
                "recordbuf-generator "
                    + System.getProperty("recordbuf.pluginVersion")
                    + " or newer"),
        result.getOutput());
    assertTrue(result.getOutput().contains("recordbufGenerator"), result.getOutput());
  }

  @Test
  void theGroovyDslConfiguresTheSameSettings() throws IOException {
    TestProject p = new TestProject(projectDir);
    p.file("settings.gradle", "rootProject.name = 'demo'\n")
        .file(
            "build.gradle",
            """
            plugins {
                id 'java'
                id 'io.github.bijnagte.recordbuf'
            }
            repositories { mavenCentral() }
            dependencies { recordbufGenerator files('%s') }
            recordbuf {
                graphql = true
                viewSuffix = 'Shape'
                option 'avro=off'
                sourceSets {
                    test {
                        graphql = false
                        srcDir 'more-protos'
                    }
                }
            }
            """
                .formatted(TestProject.slashes(stubJar)))
        .file("src/main/proto/demo/pet.proto", PET_PROTO)
        .file("more-protos/demo/vet.proto", proto("demo", "message Vet {}"));

    p.build("generateRecordbuf", "generateTestRecordbuf");

    List<String> main = p.stubArgs("main");
    List<String> mainFlags = main.subList(main.indexOf("--graphql=true"), main.indexOf("--"));
    assertEquals(
        List.of("--graphql=true", "--opt", "view_suffix=Shape", "--opt", "avro=off"), mainFlags);
    assertTrue(p.stubArgs("test").contains("--graphql=false"), p.stubArgs("test").toString());
    assertEquals(List.of(p.path("more-protos").toString()), p.stubInputs("test"));
  }
}
