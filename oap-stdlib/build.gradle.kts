import oap.gradle.aiDoc

plugins {
    id("oap.java-convention")
}

dependencies {
    api(libs.micrometer.core)
    api(libs.commons.text)
    api(libs.commons.compress)
    api(libs.commons.lang3)
    api(libs.commons.io)
    api(libs.commons.codec)
    api(libs.joda.time)
    api(libs.slf4j.api)
    api(libs.logback.classic) {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    api(libs.logback.core) {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    api(libs.fastutil)
    testImplementation(libs.assertj.core) {
        exclude(group = "net.bytebuddy", module = "byte-buddy")
    }
    testImplementation(libs.testng)
    api(libs.quartz) {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
    api(libs.guava)
    api(libs.plexus.utils)
    api(libs.commons.configuration2)
    api(libs.aircompressor)
    api(libs.zstd.jni)
    api(libs.lz4.java)
    api(libs.guava.retrying3)
    api(libs.bson4jackson)
    api(libs.oap.config)
    api(libs.commons.collections4)
    api(libs.jackson.core)
    api(libs.jackson.annotations)
    api(libs.jackson.databind)
    api(libs.jackson.dataformat.yaml)
    api(libs.jackson.dataformat.toml)
    api(libs.jackson.datatype.joda)
    api(libs.jackson.module.afterburner)
    api(libs.jackson.dataformat.xml)
    api(libs.antlr4.runtime)
    api(libs.javax.activation)
    api(libs.jol.core)
    api(libs.spotbugs.annotations)
    api(libs.netty.common)
    api(libs.netty.transport)
    api(libs.netty.buffer)
    api(libs.netty.handler)
}

aiDoc("oap-stdlib/README-dictionary.md", "oap-stdlib-dictionary.md")
aiDoc("oap-stdlib/README-extension.md", "oap-stdlib-extension.md")
