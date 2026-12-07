import oap.gradle.pinMavenMediated

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-storage-cloud"))
    api(libs.awssdk.s3)
    api(libs.awssdk.apache5.client)
}

pinMavenMediated( "io.netty", listOf( "netty-resolver" ), libs.versions.netty.awssdk.get() )
