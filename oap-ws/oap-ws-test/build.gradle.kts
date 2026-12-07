plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-ws"))
    api(project(":oap-stdlib-test"))
    api(project(":oap-application-test"))
}
