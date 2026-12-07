plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-application"))
    api(libs.capnproto.runtime)
    testImplementation(project(":oap-stdlib-test"))
    testImplementation(project(":oap-http-test"))
}
