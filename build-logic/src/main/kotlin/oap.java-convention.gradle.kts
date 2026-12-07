/*
 * Build logic of the former parent POM oap:oap.maven + BOM oap:oap-dependencies.
 */

import oap.gradle.AI_DOCS_DIR
import oap.gradle.Brotli4jNativeRule
import oap.gradle.TestSerializer
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import com.sun.management.OperatingSystemMXBean
import java.lang.management.ManagementFactory
import java.time.Duration

plugins {
    `java-library`
    checkstyle
    `maven-publish`
}

val libs = versionCatalogs.named( "libs" )
fun lib( alias: String ) = libs.findLibrary( alias ).get()
fun ver( alias: String ) = libs.findVersion( alias ).get().requiredVersion

val javaVersion = ver( "java" ).toInt()

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of( javaVersion )
    }
    withSourcesJar()
}

// --- dependency management (Maven <dependencyManagement>) ---------------------------------------
// Maven dependencyManagement forces versions, so the constraints are strict.
// Not published: the POM gets the resolved versions (versionMapping below), like the flattened Maven POM.
val oapManaged = configurations.dependencyScope( "oapManaged" )

dependencies {
    "oapManaged"( enforcedPlatform( lib( "jackson-bom" ) ) )
    constraints {
        ( libs.findBundle( "oap-bom" ).get().get() + libs.findBundle( "maven-mediated" ).get().get() ).forEach { dep ->
            add( "oapManaged", dep.module.toString() ) {
                version { strictly( dep.versionConstraint.requiredVersion ) }
            }
        }
    }
    components {
        withModule<Brotli4jNativeRule>( "com.aayushatharva.brotli4j:brotli4j" )
    }
}

sourceSets.configureEach {
    listOf( compileClasspathConfigurationName, runtimeClasspathConfigurationName, annotationProcessorConfigurationName )
        .forEach { configurations.named( it ) { extendsFrom( oapManaged.get() ) } }
}

// --- lombok + interp4j ------------------------------------------------------------------------------
dependencies {
    "api"( lib( "interp4j-core" ) )

    "compileOnly"( lib( "lombok" ) )
    "testCompileOnly"( lib( "lombok" ) )

    "annotationProcessor"( lib( "interp4j-processor" ) )
    "annotationProcessor"( lib( "lombok" ) )
    "testAnnotationProcessor"( lib( "interp4j-processor" ) )
    "testAnnotationProcessor"( lib( "lombok" ) )
}

// --- compiler ---------------------------------------------------------------------------------------
tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = javaVersion
    options.compilerArgs.addAll( listOf(
        "-parameters",
        "-Xlint:unchecked",
        "--add-modules", "java.xml,java.compiler",
        "-proc:full",
        "-Xplugin:interp4j"
    ) )
    options.isFork = true
    // parallel forked compilers: the JVM default heap (1/4 of RAM each) exhausts memory
    options.forkOptions.memoryMaximumSize = "1g"
    options.forkOptions.jvmArgs = ( options.forkOptions.jvmArgs ?: emptyList() ) + listOf(
        "--add-exports=jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED",
        "--add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED",
        "--add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
        "--add-exports=jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED"
    )
}

// --- jar ----------------------------------------------------------------------------------------------
tasks.named<Jar>( "jar" ) {
    manifest {
        attributes(
            "Implementation-Title" to project.name,
            "Implementation-Version" to project.version,
            "Implementation-Vendor" to "Open Application Platform"
        )
    }

    val readme = layout.projectDirectory.file( "README.md" ).asFile
    if( readme.isFile ) {
        from( readme ) {
            into( AI_DOCS_DIR )
            rename { "${project.name}.md" }
        }
    }
}

// --- tests (surefire) ---------------------------------------------------------------------------------
// Maven: testFailureIgnore=true. -Poap.test.failOnError=true makes red tests fail the build.
val failOnError = providers.gradleProperty( "oap.test.failOnError" ).map { it.toBoolean() }.getOrElse( false )
val physicalMemoryMb = ( ManagementFactory.getOperatingSystemMXBean()
    as OperatingSystemMXBean ).totalMemorySize / ( 1024 * 1024 )
val testSerializer = gradle.sharedServices.registerIfAbsent( "oapTestSerializer", TestSerializer::class ) {
    maxParallelUsages = 1
}

tasks.withType<Test>().configureEach {
    useTestNG()
    usesService( testSerializer )

    enableAssertions = true
    jvmArgs(
        "--add-opens=java.base/java.lang=ALL-UNNAMED",
        "--add-opens=java.base/java.math=ALL-UNNAMED",
        "--add-opens=java.base/java.util=ALL-UNNAMED",
        "--add-opens=java.base/java.util.stream=ALL-UNNAMED",
        "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED",
        "--add-opens=java.base/java.util.concurrent.atomic=ALL-UNNAMED",
        "--add-opens=java.base/java.net=ALL-UNNAMED",
        "--add-opens=java.base/java.text=ALL-UNNAMED",
        "--add-opens=java.base/java.io=ALL-UNNAMED",
        "--add-opens=java.base/java.nio=ALL-UNNAMED",
        "--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED",
        "--add-opens=java.sql/java.sql=ALL-UNNAMED"
    )

    include( "**/*Test.class" )
    exclude( "**/*Performance.class", "**/*Perf.class" )

    // surefire did not set -Xmx: the JVM default is 1/4 of physical RAM (Gradle defaults to 512m)
    maxHeapSize = "${physicalMemoryMb / 4}m"

    ignoreFailures = !failOnError
    if( !failOnError ) {
        // a run with ignored red tests ends successfully: rerun it next time instead of UP-TO-DATE / FROM-CACHE
        val junitXml = reports.junitXml.outputLocation
        outputs.upToDateWhen {
            junitXml.get().asFile.walk()
                .filter { it.isFile && it.extension == "xml" }
                .none { file -> file.useLines { lines -> lines.any { "<failure" in it || "<error" in it } } }
        }
        outputs.doNotCacheIf( "test failures are ignored (oap.test.failOnError=false)" ) { true }
    }
    timeout = Duration.ofSeconds( 4800 )

    testLogging {
        events( TestLogEvent.FAILED )
        exceptionFormat = TestExceptionFormat.FULL
    }
}

// --- checkstyle ---------------------------------------------------------------------------------------
checkstyle {
    toolVersion = ver( "gradle-checkstyle" )
    config = resources.text.fromUri( "https://raw.githubusercontent.com/oaplatform/oap-maven/master/.idea/checkstyle.xml" )
    isIgnoreFailures = false
}

tasks.withType<Checkstyle>().configureEach {
    reports {
        xml.required = false
        html.required = false
    }
}

// --- publishing ---------------------------------------------------------------------------------------
tasks.withType<GenerateModuleMetadata>().configureEach {
    enabled = false
}

val repositoryUser = providers.gradleProperty( "oap.repository.user" ).orNull
val repositoryPassword = providers.gradleProperty( "oap.repository.password" ).orElse( providers.environmentVariable( "CODEARTIFACT_AUTH_TOKEN" ) ).orNull

// only one of user/password: fail with a clear message instead of an anonymous upload and a bare HTTP 401
if( ( repositoryUser == null ) != ( repositoryPassword == null ) ) {
    tasks.withType<PublishToMavenRepository>().configureEach {
        doFirst {
            throw GradleException( "oap repository credentials: both oap.repository.user and oap.repository.password (or CODEARTIFACT_AUTH_TOKEN) are required" )
        }
    }
}

publishing {
    publications {
        create<MavenPublication>( "maven" ) {
            from( components[ "java" ] )
            versionMapping {
                allVariants {
                    fromResolutionResult()
                }
            }
        }
    }
    repositories {
        maven {
            name = "oap"
            url = uri( providers.gradleProperty( "altRepositoryUri" ).getOrElse( "https://maven.xenoss.net/repository/oap-maven/" ) )
            if( repositoryUser != null && repositoryPassword != null ) {
                credentials {
                    username = repositoryUser
                    password = repositoryPassword
                }
            }
        }
    }
}
