plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-message-client"))
    api(project(":oap-message-server"))
    api(project(":oap-stdlib-test"))
    api(project(":oap-application-test"))
}
