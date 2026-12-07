plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-application"))
    api(project(":oap-stdlib-test"))
    api(project(":oap-http-test"))
}
