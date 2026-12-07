import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-http"))
}

aiDoc("oap-message/README.md", "oap-message.md")
