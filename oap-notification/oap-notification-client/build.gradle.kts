import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
}

aiDoc("oap-notification/README.md", "oap-notification.md")
