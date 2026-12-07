import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    testImplementation(project(":oap-stdlib-test"))
    testImplementation(project(":oap-http-test"))
    testImplementation(project(":oap-application-test"))
    api(libs.jol.core)
}

aiDoc("oap-storage/README.md", "oap-storage-overview.md")
