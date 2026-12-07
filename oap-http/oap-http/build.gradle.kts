import oap.gradle.aiDoc
import oap.gradle.pinMavenMediated

plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    testImplementation(project(":oap-stdlib-test"))
    api(libs.undertow.core)
    api(libs.apache.httpcore)
    api(libs.apache.httpclient)
    api(libs.apache.httpcorenio)
    api(libs.apache.httpasyncclient) {
        exclude(group = "org.apache.httpcomponents", module = "httpcore")
        exclude(group = "org.apache.httpcomponents", module = "httpcore-nio")
        exclude(group = "org.apache.httpcomponents", module = "httpclient")
    }
    api(libs.apache.httpmime) {
        exclude(group = "org.apache.httpcomponents", module = "httpclient")
    }
    api(libs.jetty.client)
    api(libs.jetty.compression.gzip)
    api(libs.jetty.compression.brotli)
    api(libs.jetty.compression.zstandard)
    api(libs.dnsjava)
}

pinMavenMediated( "commons-logging", listOf( "commons-logging" ), libs.versions.commons.logging.get() )
aiDoc("oap-http/README.md", "oap-http-overview.md")
