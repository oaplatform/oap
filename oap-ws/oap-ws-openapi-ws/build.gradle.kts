plugins {
    id("oap.java-convention")
}

dependencies {
    api(project(":oap-stdlib"))
    api(project(":oap-ws-openapi"))
    api(project(":oap-ws-sso-api"))
    api(project(":oap-ws-api-ws"))
    testImplementation(project(":oap-ws-test"))
}
