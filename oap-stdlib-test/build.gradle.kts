plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(libs.oap.teamcity)
    api(libs.testng)
    api(libs.assertj.core) {
        exclude(group = "net.bytebuddy", module = "byte-buddy")
    }
    api(libs.byte.buddy)
    api(libs.mockito.core)
    api(libs.testcontainers.core) {
        exclude(group = "org.slf4j", module = "slf4j-api")
    }
}
