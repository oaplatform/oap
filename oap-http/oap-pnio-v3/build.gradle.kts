import oap.gradle.pinMavenMediated

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-http"))
    api(project(":oap-highload"))
    api(project(":oap-ws"))
    testImplementation(project(":oap-stdlib-test"))
    testImplementation(project(":oap-http-test"))
}

pinMavenMediated( "net.java.dev.jna", listOf( "jna" ), libs.versions.jna.get() )
