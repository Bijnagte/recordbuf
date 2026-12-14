package bijnagte.recordbuf.plugin.cli;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * A stand-in for the generator's embedded entry point, for the plugin's functional tests. The tests
 * compile it into a jar with {@code @VARIANT@} replaced.
 *
 * <p>It records its arguments in {@code stub/args.txt} under {@code --resources-out}, checks that
 * {@code --protoc} runs and that protoc accepts the inputs with the include roots, then writes one
 * {@code stub.<Stem>Stub} class per proto, a {@code graphql/stub/<stem>.graphqls} resource per
 * proto when {@code --graphql=true}, and a {@code stubpj.<Stem>Proto} class per proto into {@code
 * --protobuf-java-out} when given. With {@code --avro-native=false} it writes a {@code
 * stub.<Stem>Avro} class per proto instead of {@code stub.<Stem>AvroConverter}, as the generator
 * does when the native Avro output is off. {@code --opt stub_fail=true} makes it exit 1.
 */
public final class Embedded {
  static final String VARIANT = "@VARIANT@";

  private Embedded() {}

  /**
   * Runs the stub {@code generate} command.
   *
   * @return 0 on success, 1 on failure
   */
  public static int run(String[] args, PrintWriter out, PrintWriter err) {
    try {
      return generate(List.of(args), out, err);
    } catch (IOException e) {
      err.println("stub generator: " + e);
      return 1;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return 1;
    } finally {
      out.flush();
      err.flush();
    }
  }

  private static int generate(List<String> args, PrintWriter out, PrintWriter err)
      throws IOException, InterruptedException {
    if (!args.get(0).equals("generate")) {
      err.println("stub generator: expected generate but was " + args.get(0));
      return 2;
    }
    List<Path> includes = new ArrayList<>();
    List<String> opts = new ArrayList<>();
    List<String> flags = new ArrayList<>();
    List<Path> inputs = new ArrayList<>();
    Path protoc = null;
    Path javaOut = null;
    Path resourcesOut = null;
    Path protobufJavaOut = null;
    for (int i = 1; i < args.size(); i++) {
      String a = args.get(i);
      switch (a) {
        case "-I" -> includes.add(Path.of(args.get(++i)));
        case "--protoc" -> protoc = Path.of(args.get(++i));
        case "--out" -> javaOut = Path.of(args.get(++i));
        case "--resources-out" -> resourcesOut = Path.of(args.get(++i));
        case "--protobuf-java-out" -> protobufJavaOut = Path.of(args.get(++i));
        case "--opt" -> opts.add(args.get(++i));
        case "--" -> {
          for (i++; i < args.size(); i++) {
            inputs.add(Path.of(args.get(i)));
          }
        }
        default -> flags.add(a);
      }
    }
    write(resourcesOut.resolve("stub/args.txt"), String.join("\n", args) + "\n");
    write(resourcesOut.resolve("stub/variant.txt"), VARIANT + "\n");
    if (opts.contains("stub_fail=true")) {
      err.println("stub generator failed on request");
      return 1;
    }
    if (exec(List.of(protoc.toString(), "--version"), err) != 0) {
      err.println("stub generator: --protoc " + protoc + " does not run");
      return 1;
    }

    List<String> names = new ArrayList<>();
    for (Path input : inputs) {
      try (Stream<Path> walk = Files.walk(input)) {
        for (Path p : walk.filter(p -> p.toString().endsWith(".proto")).sorted().toList()) {
          names.add(input.relativize(p).toString().replace(File.separatorChar, '/'));
        }
      }
    }
    List<String> command = new ArrayList<>();
    command.add(protoc.toString());
    command.add("--descriptor_set_out=" + Files.createTempFile("stub", ".pb"));
    for (Path root : inputs) {
      command.add("-I" + root);
    }
    for (Path root : includes) {
      command.add("-I" + root);
    }
    command.addAll(names);
    if (exec(command, err) != 0) {
      err.println("stub generator: protoc rejected the inputs");
      return 1;
    }

    boolean graphql = flags.contains("--graphql=true");
    boolean nativeAvro = !flags.contains("--avro-native=false");
    for (String name : names) {
      String stem = name.substring(name.lastIndexOf('/') + 1, name.length() - ".proto".length());
      String type = stem.substring(0, 1).toUpperCase(Locale.ROOT) + stem.substring(1);
      write(
          javaOut.resolve("stub/" + type + "Stub.java"),
          "package stub;\n\npublic final class "
              + type
              + "Stub {\n  public static final String VARIANT = \""
              + VARIANT
              + "\";\n}\n");
      if (graphql) {
        write(resourcesOut.resolve("graphql/stub/" + stem + ".graphqls"), "type " + type + "\n");
      }
      if (nativeAvro) {
        write(
            javaOut.resolve("stub/" + type + "AvroConverter.java"),
            "package stub;\n\npublic final class " + type + "AvroConverter {}\n");
      } else {
        write(
            javaOut.resolve("stub/" + type + "Avro.java"),
            "package stub;\n\npublic final class " + type + "Avro {}\n");
      }
      if (protobufJavaOut != null) {
        write(
            protobufJavaOut.resolve("stubpj/" + type + "Proto.java"),
            "package stubpj;\n\npublic final class " + type + "Proto {}\n");
      }
    }
    out.println("stub generated " + names.size() + " protos");
    return 0;
  }

  private static int exec(List<String> command, PrintWriter err)
      throws IOException, InterruptedException {
    Process process;
    try {
      process = new ProcessBuilder(command).redirectErrorStream(true).start();
    } catch (IOException e) {
      err.println("stub generator: cannot start " + command.get(0) + ": " + e.getMessage());
      return -1;
    }
    String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    int exit = process.waitFor();
    if (exit != 0) {
      err.println(output);
    }
    return exit;
  }

  private static void write(Path file, String content) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, content);
  }
}
