plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-http"))
    api(libs.micrometer.core)
    api(libs.micrometer.registry.prometheus)
    testImplementation(project(":oap-stdlib-test"))
    testImplementation(project(":oap-http-test"))
}
