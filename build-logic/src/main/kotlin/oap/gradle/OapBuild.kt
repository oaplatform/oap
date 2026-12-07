package oap.gradle

import org.gradle.api.Project
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import org.gradle.jvm.tasks.Jar
import org.gradle.kotlin.dsl.named

/**
 * Serializes test tasks across modules: compilation runs in parallel, tests run one module at a time
 * (as with Maven: integration tests share ports, containers and the file system).
 */
abstract class TestSerializer : BuildService<BuildServiceParameters.None>

/**
 * brotli4j selects its native library with OS-activated Maven profiles, which Gradle ignores.
 * Adds `native-<os>-<arch>` to the runtime variant (resolution only, published POMs are not affected).
 */
abstract class Brotli4jNativeRule : ComponentMetadataRule {
    override fun execute( context: ComponentMetadataContext ) {
        val version = context.details.id.version
        val os = System.getProperty( "os.name" ).lowercase()
        val platform = when {
            os.contains( "win" ) -> "windows"
            os.contains( "mac" ) -> "osx"
            else -> "linux"
        }
        val arch = when( System.getProperty( "os.arch" ) ) {
            "amd64", "x86_64" -> "x86_64"
            "aarch64", "arm64" -> "aarch64"
            else -> System.getProperty( "os.arch" )
        }
        context.details.withVariant( "runtime" ) {
            withDependencies {
                add( "com.aayushatharva.brotli4j:native-$platform-$arch:$version" )
            }
        }
    }
}

/**
 * Pins `group:module` to the version Maven "nearest wins" mediation selected for this module.
 * Resolution only: the published POM is not affected.
 */
fun Project.pinMavenMediated( group: String, modules: List<String>, version: String ) {
    dependencies.constraints {
        modules.forEach { module ->
            add( "oapManaged", "$group:$module" ) {
                version { strictly( version ) }
                because( "Maven nearest-wins mediation" )
            }
        }
    }
}

const val AI_DOCS_DIR = "META-INF/ai"

/**
 * Adds a markdown document to the module jar as `META-INF/ai/<name>`.
 *
 * @param path file path relative to the root project directory
 */
fun Project.aiDoc( path: String, name: String ) {
    val doc = rootProject.file( path )
    require( doc.isFile ) { "$path not found" }
    tasks.named<Jar>( "jar" ) {
        from( doc ) {
            into( AI_DOCS_DIR )
            rename { name }
        }
    }
}
