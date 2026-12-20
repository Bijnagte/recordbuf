package io.github.bijnagte.petstore.scenarios;

import java.io.File;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.platform.launcher.LauncherSession;
import org.junit.platform.launcher.LauncherSessionListener;

/**
 * Runs the native executable for the {@code External*ScenariosIT} classes, which need a running
 * app: it launches the executable on a free port (Quarkus 4 serves HTTP, GraphQL and gRPC on the
 * same one), waits until it answers {@code GET /pets}, points the scenarios at it, and stops it
 * when the test session ends.
 *
 * <p>It does nothing unless {@code petstore.native.executable} is set, which only the {@code
 * native} profile of {@code pom.xml} does for its failsafe run, so an ordinary build never starts
 * it.
 */
public final class NativeAppSessionListener implements LauncherSessionListener {
  private static final String EXECUTABLE_PROPERTY = "petstore.native.executable";
  private static final String LOG_PROPERTY = "petstore.native.log";

  private Process process;

  @Override
  public void launcherSessionOpened(LauncherSession session) {
    String executable = System.getProperty(EXECUTABLE_PROPERTY);
    if (executable == null || executable.isBlank()) {
      return;
    }
    try {
      start(new File(executable));
    } catch (IOException | InterruptedException e) {
      stop();
      throw new IllegalStateException("could not start the native executable " + executable, e);
    }
  }

  @Override
  public void launcherSessionClosed(LauncherSession session) {
    stop();
  }

  private void start(File executable) throws IOException, InterruptedException {
    int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    File log = new File(System.getProperty(LOG_PROPERTY, "target/native-scenarios/app.log"));
    Files.createDirectories(log.getAbsoluteFile().getParentFile().toPath());
    ProcessBuilder builder =
        new ProcessBuilder(executable.getAbsolutePath(), "-Dquarkus.http.port=" + port);
    builder.redirectErrorStream(true);
    builder.redirectOutput(log);
    process = builder.start();

    HttpClient client = HttpClient.newHttpClient();
    // A probe that gets no answer within 2 s counts as "not ready yet" (HttpTimeoutException is an
    // IOException), so one hung connection cannot outlast the overall deadline.
    HttpRequest request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/pets"))
            .timeout(Duration.ofSeconds(2))
            .GET()
            .build();
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
    boolean ready = false;
    while (!ready && process.isAlive() && System.nanoTime() < deadline) {
      try {
        client.send(request, HttpResponse.BodyHandlers.discarding());
        ready = true;
      } catch (IOException e) {
        Thread.sleep(100);
      }
    }
    if (!ready) {
      throw new IllegalStateException("The native executable did not answer GET /pets; see " + log);
    }
    System.setProperty("petstore.http.url", "http://localhost:" + port);
    System.setProperty("petstore.grpc.host", "localhost");
    System.setProperty("petstore.grpc.port", Integer.toString(port));
    System.setProperty("petstore.subscriptions", "graphql-ws");
  }

  private void stop() {
    Process running = process;
    process = null;
    if (running == null) {
      return;
    }
    running.destroy();
    try {
      if (!running.waitFor(10, TimeUnit.SECONDS)) {
        running.destroyForcibly().waitFor();
      }
    } catch (InterruptedException e) {
      running.destroyForcibly();
      Thread.currentThread().interrupt();
    }
  }
}
