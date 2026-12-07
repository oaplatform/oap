import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(libs.javax.mail) {
        exclude(group = "javax.activation", module = "activation")
    }
    api(project(":oap-stdlib"))
    api(libs.commons.codec)
    api(libs.velocity.engine.core)
    api(libs.javax.activation)
}

aiDoc("oap-mail/README.md", "oap-mail-overview.md")
