import oap.gradle.pinMavenMediated

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-notification-mqtt"))
    api(project(":oap-stdlib-test"))
    api(libs.testcontainers.core)
}

// hivemq-mqtt-client is nearer than oap-stdlib: Maven resolves netty 4.1
pinMavenMediated(
    "io.netty",
    listOf( "netty-buffer", "netty-common", "netty-handler", "netty-resolver", "netty-transport", "netty-transport-native-unix-common", "netty-codec" ),
    libs.versions.netty.hivemq.get()
)
