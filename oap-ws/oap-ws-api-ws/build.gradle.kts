plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-ws"))
    testImplementation(project(":oap-ws-test"))
    api(project(":oap-ws-api-api"))
    api(project(":oap-ws-sso-api"))
}
