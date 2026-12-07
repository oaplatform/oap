import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-http"))
    api(project(":oap-application-cli"))
    api(project(":oap-application-annotation"))
}

aiDoc("oap-application/oap-application/README-remote.md", "oap-application-remote.md")
