import net.ltgt.gradle.errorprone.errorprone

// The recordbuf Gradle plugin build (KTD5, KTD11). It is an included build, so the root's
// `subprojects {}` gates do not reach it: Spotless, Checkstyle, Error Prone with NullAway, -Werror and
// the Central publishing setup are wired here, mirroring the root build.gradle.kts and the other modules.
plugins {
    `java-gradle-plugin`
    `maven-publish`
    alias(libs.plugins.spotless)
    alias(libs.plugins.gradle.errorprone)
    checkstyle
}

// Same group and version rule as the root: `releaseVersion` (command-line -P reaches included builds),
// a SNAPSHOT for local builds.
group = "io.github.bijnagte.recordbuf"
version = providers.gradleProperty("releaseVersion").getOrElse("0.0.1-SNAPSHOT")

java {
    // Compile on the project's Java 25 toolchain, but see `options.release` below.
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
    }
    // Central requires a -sources.jar and a -javadoc.jar next to every jar.
    withSourcesJar()
    withJavadocJar()
}

repositories {
    mavenCentral()
}

dependencies {
    compileOnly(libs.jspecify)
    errorprone(libs.nullaway)
    errorprone(libs.error.prone.core)
}

// The plugin runs inside the adopter's Gradle JVM, which may be older than the project's Java 25 toolchain
// (Gradle 9 needs Java 17+). A documented exception to the project's Java 25 rule: the plugin's bytecode and
// API usage are limited to Java 17.
tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.compilerArgs.addAll(listOf("-Xlint:deprecation,unchecked", "-Werror"))
    options.errorprone {
        error("UnnecessarilyFullyQualified")
        error("NullAway")
        option("NullAway:OnlyNullMarked", "true")
        // The same promoted advisory checks as every other Error Prone module.
        error("ConstantField")
        error("FieldCanBeStatic")
        error("FieldCanBeFinal")
        error("FieldCanBeLocal")
        error("MethodCanBeStatic")
        error("MissingBraces")
        error("MixedArrayDimensions")
        error("MultiVariableDeclaration")
        error("MultipleTopLevelClasses")
        error("PublicApiNamedStreamShouldReturnStream")
        error("SwitchDefault")
        error("SymbolToString")
        error("ThrowsUncheckedException")
        error("TypeParameterNaming")
        error("TypeToString")
        error("UnnecessaryBoxedAssignment")
        error("UnnecessaryBoxedVariable")
        error("UseEnumSwitch")
        error("VarWithPrimitive")
    }
}

// doclint stays on for everything that breaks a javadoc, but not its `missing` group (same as the root).
tasks.withType<Javadoc>().configureEach {
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}

gradlePlugin {
    plugins {
        create("recordbuf") {
            id = "io.github.bijnagte.recordbuf"
            implementationClass = "bijnagte.recordbuf.gradle.RecordbufPlugin"
            displayName = "recordbuf"
            description = "Generates Java records and protobuf codecs from .proto files with recordbuf."
        }
    }
}

// Unit tests (JUnit 5) and the functional tests (Gradle TestKit), which `check` runs. The functional
// tests run the plugin against a stub generator compiled at test time from `src/functionalTest/stub-generator`,
// and resolve the real protoc from Maven Central.
val stubGeneratorSource = layout.projectDirectory.dir("src/functionalTest/stub-generator")
testing {
    suites {
        register<JvmTestSuite>("functionalTest") {
            useJUnitJupiter(libs.versions.junit.jupiter.get())
            dependencies {
                runtimeOnly(libs.junit.platform.launcher)
            }
            targets.configureEach {
                testTask.configure {
                    inputs.dir(stubGeneratorSource).withPathSensitivity(PathSensitivity.RELATIVE)
                    systemProperty("recordbuf.stubGeneratorSource", stubGeneratorSource.asFile.absolutePath)
                    systemProperty("recordbuf.pluginVersion", project.version.toString())
                    systemProperty("recordbuf.protocVersion", libs.versions.protobuf.get())
                }
            }
        }
        named<JvmTestSuite>("test") {
            useJUnitJupiter(libs.versions.junit.jupiter.get())
            dependencies {
                // The unit tests apply the plugin with ProjectBuilder, which needs the Gradle API at runtime.
                implementation(gradleApi())
                runtimeOnly(libs.junit.platform.launcher)
            }
        }
    }
}

gradlePlugin.testSourceSets(sourceSets["functionalTest"])

tasks.named("check") {
    dependsOn(testing.suites.named("functionalTest"))
}

// A functional test fails with the output of the build it ran. In CI the log is all there is to see it in.
tasks.withType<Test>().configureEach {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// The plugin version, for the generator dependency's default coordinates (KTD6), and the catalog's protobuf
// version, for the default protoc: written at build time into a resource on the plugin classpath.
val generatePluginProperties =
    tasks.register<WriteProperties>("generatePluginProperties") {
        destinationFile = layout.buildDirectory.file("generated/recordbuf/plugin.properties")
        property("version", project.version.toString())
        property("protocVersion", libs.versions.protobuf.get())
    }

tasks.processResources {
    from(generatePluginProperties) {
        into("META-INF/recordbuf")
    }
}

spotless {
    java {
        target("src/**/*.java")
        // Cleanup stays off, as in the root build (a stale-classloader NoClassDefFoundError in
        // Spotless 8.11 with GJF 2.0.0); unused imports are enforced by Checkstyle.
        googleJavaFormat(libs.versions.google.java.format.get()).cleanup(false)
    }
}

checkstyle {
    toolVersion = libs.versions.checkstyle.get()
    // The repository's single config; it resolves its suppressions through ${config_loc}.
    configDirectory = layout.projectDirectory.dir("../config/checkstyle")
}

// POM metadata shared by every published module: mirrors recordbufPom in the root build.gradle.kts.
fun MavenPublication.recordbufPom(pomName: String, pomDescription: String) {
    pom {
        name.set(pomName)
        description.set(pomDescription)
        url.set("https://github.com/Bijnagte/recordbuf")
        inceptionYear.set("2026")
        licenses {
            license {
                name.set("MIT License")
                url.set("https://opensource.org/license/mit")
                distribution.set("repo")
            }
        }
        developers {
            developer {
                id.set("Bijnagte")
                name.set("Dylan Bijnagte")
                url.set("https://github.com/Bijnagte")
            }
        }
        scm {
            url.set("https://github.com/Bijnagte/recordbuf")
            connection.set("scm:git:https://github.com/Bijnagte/recordbuf.git")
            developerConnection.set("scm:git:ssh://git@github.com/Bijnagte/recordbuf.git")
        }
    }
}

// java-gradle-plugin creates the plugin jar publication and the plugin marker publication
// (io.github.bijnagte.recordbuf.gradle.plugin); both need the full Central POM fields.
publishing {
    publications.withType<MavenPublication>().configureEach {
        if (name.endsWith("PluginMarkerMaven")) {
            recordbufPom(
                "recordbuf Gradle plugin marker",
                "Plugin marker for the io.github.bijnagte.recordbuf Gradle plugin, which generates Java records and protobuf codecs with recordbuf."
            )
        } else {
            recordbufPom(
                "recordbuf-gradle-plugin",
                "recordbuf: Gradle plugin that generates Java records and protobuf codecs from .proto files."
            )
        }
    }
    repositories {
        maven {
            // The root's staging repository: the root's jreleaserDeploy signs and uploads it as one deployment.
            name = "staging"
            url = uri(layout.projectDirectory.dir("../build/staging-deploy"))
        }
    }
}
