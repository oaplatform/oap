plugins {
    id("oap.java-convention")
}

dependencies {
    api(libs.nimbus.jose.jwt)
    api(project(":oap-stdlib"))
    api(project(":oap-ws"))
    testImplementation(project(":oap-ws-test"))
}
