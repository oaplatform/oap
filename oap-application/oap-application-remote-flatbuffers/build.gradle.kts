plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-application"))
    api(libs.flatbuffers.java)
    testImplementation(project(":oap-stdlib-test"))
    testImplementation(project(":oap-http-test"))
}
