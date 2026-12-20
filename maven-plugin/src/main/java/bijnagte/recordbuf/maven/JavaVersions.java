package bijnagte.recordbuf.maven;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.maven.plugin.MojoExecutionException;

/**
 * Checks that the JVM the generator is forked on is new enough. The generator needs Java 25 or
 * newer: any later JDK works, an older one fails inside the fork with a class-version error that
 * says nothing about recordbuf, so the plugin says it first.
 */
final class JavaVersions {
  /** The oldest Java the generator runs on. */
  static final int MINIMUM = 25;

  private static final Pattern SPECIFICATION_VERSION =
      Pattern.compile("java\\.specification\\.version\\s*=\\s*(\\S+)");

  private JavaVersions() {}

  /**
   * The feature version (such as 25) from the output of {@code java -XshowSettings:properties
   * -version}, or {@code -1} when it names none. The legacy {@code 1.8} form is 8.
   */
  static int parseFeatureVersion(String output) {
    Matcher matcher = SPECIFICATION_VERSION.matcher(output);
    if (!matcher.find()) {
      return -1;
    }
    String version = matcher.group(1);
    if (version.startsWith("1.")) {
      version = version.substring(2);
    }
    try {
      return Integer.parseInt(version);
    } catch (NumberFormatException e) {
      return -1;
    }
  }

  /** The feature version of a Java executable, found by running it. */
  static int featureVersion(File java, File workingDirectory) throws IOException {
    GeneratorLauncher.Result result =
        GeneratorLauncher.execute(
            List.of(java.getAbsolutePath(), "-XshowSettings:properties", "-version"),
            workingDirectory);
    return parseFeatureVersion(result.combined());
  }

  /**
   * Fails unless {@code found} is at least {@link #MINIMUM}.
   *
   * @param found the feature version, or {@code -1} when it could not be read (then the run goes
   *     on: the generator reports its own failure)
   * @param java the executable that was checked, for the message
   * @throws MojoExecutionException when the JVM is older than the generator needs
   */
  static void require(int found, File java) throws MojoExecutionException {
    if (found >= 0 && found < MINIMUM) {
      throw new MojoExecutionException(
          "recordbuf: the generator needs Java "
              + MINIMUM
              + " or newer, but "
              + java
              + " is Java "
              + found
              + ". Run Maven on a newer JDK, or set the javaExecutable parameter of the recordbuf"
              + " plugin (-Drecordbuf.java=...) to a JDK "
              + MINIMUM
              + " or newer.");
    }
  }
}
