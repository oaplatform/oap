/*
 * ANTLR modules: the generated parser is committed to git (src/main/java-antlr-generated).
 * `gradlew :<module>:generateAntlr` regenerates it (the former Maven profile `antlr`); it is not part of `build`.
 */

plugins {
    id( "oap.java-convention" )
}

interface OapAntlrExtension {
    /** Java package of the generated sources, e.g. `oap.jpath`. */
    val packageName: Property<String>

    /** Pass the output directory as `-lib` (grammars importing tokenVocab of another grammar). */
    val useLib: Property<Boolean>
}

val antlr = extensions.create<OapAntlrExtension>( "oapAntlr" )
antlr.useLib.convention( false )

val libs = versionCatalogs.named( "libs" )

val generatedDir = layout.projectDirectory.dir( "src/main/java-antlr-generated" )
val grammarDir = layout.projectDirectory.dir( "src/main/antlr4" )

sourceSets.named( "main" ) {
    java.srcDir( generatedDir )
}

// Maven checkstyle checked src/main/java and src/test/java only
tasks.named<Checkstyle>( "checkstyleMain" ) {
    setSource( fileTree( "src/main/java" ) )
}

val antlrTool = configurations.dependencyScope( "antlrTool" )
val antlrToolClasspath = configurations.resolvable( "antlrToolClasspath" ) {
    extendsFrom( antlrTool.get() )
}

dependencies {
    "antlrTool"( libs.findLibrary( "antlr4-tool" ).get() )
}

tasks.register<JavaExec>( "generateAntlr" ) {
    group = "build"
    description = "Regenerates src/main/java-antlr-generated from src/main/antlr4"

    classpath = files( antlrToolClasspath )
    mainClass = "org.antlr.v4.Tool"
    workingDir = grammarDir.asFile

    val outputDir = antlr.packageName.map { generatedDir.dir( it.replace( '.', '/' ) ).asFile.absolutePath }
    val grammars = grammarDir.asFileTree.matching { include( "*.g4" ) }

    inputs.files( grammars )
    outputs.dir( outputDir )

    argumentProviders.add( CommandLineArgumentProvider {
        val out = outputDir.get()
        // relative grammar names: "// Generated from JPath.g4 by ANTLR"
        listOf( "-encoding", "UTF-8", "-o", out ) +
            ( if( antlr.useLib.get() ) listOf( "-lib", out ) else emptyList() ) +
            grammars.files.map { it.name }.sorted()
    } )
}
