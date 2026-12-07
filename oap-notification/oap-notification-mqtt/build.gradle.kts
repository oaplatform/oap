import oap.gradle.pinMavenMediated

plugins {
    id("oap.java-convention")
}

dependencies {
    api(libs.hivemq.mqtt.client)
    api(project(":oap-notification-client"))
    api(project(":oap-application-annotation"))
}

// hivemq-mqtt-client is nearer than oap-stdlib: Maven resolves netty 4.1
pinMavenMediated(
    "io.netty",
    listOf( "netty-buffer", "netty-common", "netty-handler", "netty-resolver", "netty-transport", "netty-transport-native-unix-common", "netty-codec" ),
    libs.versions.netty.hivemq.get()
)
