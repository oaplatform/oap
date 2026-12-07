plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-ws"))
    api(project(":oap-template"))
    testImplementation(project(":oap-ws-test"))
    testImplementation(project(":oap-stdlib-test"))
}
