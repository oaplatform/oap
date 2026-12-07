import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-json-schema"))
    api(project(":oap-application"))
    api(project(":oap-template"))
    api(libs.javassist)
}

aiDoc("oap-ws/README.md", "oap-ws-overview.md")
