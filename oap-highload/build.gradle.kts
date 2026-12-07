import oap.gradle.pinMavenMediated

plugins {
    id("oap.java-convention")
}

dependencies {
    api(libs.affinity)
    testImplementation(project(":oap-stdlib-test"))
}

pinMavenMediated( "net.java.dev.jna", listOf( "jna" ), libs.versions.jna.get() )
