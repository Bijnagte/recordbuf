/**
 * The recordbuf Maven plugin: generates Java records and protobuf codecs from {@code .proto} files,
 * mirroring the {@code io.github.bijnagte.recordbuf} Gradle plugin.
 *
 * <p>The plugin never compiles against the generator: it runs the generator's embedded entry point,
 * {@code bijnagte.recordbuf.plugin.cli.Embedded.run}, on a forked JVM, so any generator version
 * that has that method works.
 */
@NullMarked
package bijnagte.recordbuf.maven;

import org.jspecify.annotations.NullMarked;
