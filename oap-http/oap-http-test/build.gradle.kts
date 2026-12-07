import oap.gradle.pinMavenMediated

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-http"))
    api(project(":oap-stdlib-test"))
    api(libs.json.unit.assertj)
}

pinMavenMediated( "commons-logging", listOf( "commons-logging" ), libs.versions.commons.logging.get() )
